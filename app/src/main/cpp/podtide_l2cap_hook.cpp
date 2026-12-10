/*
 * PodTide - AirPods companion for Android
 * SPDX-License-Identifier: GPL-3.0-or-later
 *
 * Native L2CAP Basic-Mode hook for Android 13-16 Bluetooth stacks (Qualcomm
 * libbluetooth_qti.so and AOSP libbluetooth_jni.so), incorporating runtime
 * derivation of tL2C_CCB::ertm_info.allowed_modes (LibrePods #872) with PAC-RET
 * and ELF st_size bounds safety.
 */

#include "podtide_l2cap_hook.h"

#include <android/log.h>
#include <atomic>
#include <cerrno>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <elf.h>
#include <fcntl.h>
#include <jni.h>
#include <mutex>
#include <string>
#include <sys/stat.h>
#include <unistd.h>
#include <vector>

extern "C" {
#include "xz.h"
}

#define LOG_TAG "PodTideHook"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

constexpr uint8_t kL2capFcrChanOptBasic = 1;
constexpr int kMinAllowedModesOffset = 0x20;
constexpr int kMaxAllowedModesOffset = 0x400;

HookFunType g_hook_func = nullptr;
std::mutex g_hook_mutex;

struct StackHookSlot {
    uint8_t (*original_fn)(void *) = nullptr;
    std::atomic<int> allowed_modes_offset{-1};
    std::atomic<bool> hooked{false};
    std::atomic<uint64_t> forced_basic_count{0};
};

StackHookSlot g_qti_slot;
StackHookSlot g_jni_slot;

struct SymbolMatch {
    uint64_t value = 0;
    uint64_t size = 0;
};

#if defined(__aarch64__)
/**
 * Derives the byte offset of `ccb->ertm_info.allowed_modes` from the body of
 * `l2c_fcr_chk_chan_modes(tL2C_CCB *p_ccb)`.
 *
 * The function returns `p_ccb->ertm_info.allowed_modes` (`uint8_t`) in `w0`, so
 * the final `LDRB w0, [xN, #imm12]` before function return encodes the field
 * offset. Stops on standard `RET` as well as ARMv8.3 PAC returns (`RETAA`/`RETAB`)
 * used on modern Qualcomm Snapdragon builds, and respects ELF `st_size` so we
 * never scan into an adjacent function.
 */
int deriveAllowedModesOffset(const uint32_t *fn, size_t max_insns) {
    int found = -1;
    for (size_t i = 0; i < max_insns; ++i) {
        uint32_t insn = fn[i];
        // RET (0xD65F03C0), RETAA (0xD65F0BFF), RETAB (0xD65F0FFF)
        if (insn == 0xD65F03C0u || insn == 0xD65F0BFFu || insn == 0xD65F0FFFu) {
            break;
        }
        // ARM64 LDRB (unsigned immediate): 0x39400000 | (imm12 << 10) | (Rn << 5) | Rt
        if ((insn & 0xFFC00000u) == 0x39400000u && (insn & 0x1Fu) == 0u) {
            int candidate = static_cast<int>((insn >> 10) & 0xFFFu);
            if (candidate >= kMinAllowedModesOffset && candidate <= kMaxAllowedModesOffset) {
                found = candidate;
            }
        }
    }
    return found;
}
#else
int deriveAllowedModesOffset(const uint32_t *, size_t) {
    return -1;
}
#endif

uint8_t handleChkChanModes(StackHookSlot &slot, const char *stack_label, void *p_ccb) {
    uint8_t orig = 0;
    if (slot.original_fn) {
        orig = slot.original_fn(p_ccb);
    }
    // Preserve native behavior for every channel that negotiated ERTM/Streaming normally.
    if (orig != 0) {
        return orig;
    }

    int off = slot.allowed_modes_offset.load(std::memory_order_relaxed);
    bool wrote_struct = false;
    if (p_ccb != nullptr && off >= kMinAllowedModesOffset && off <= kMaxAllowedModesOffset) {
        auto *allowed = reinterpret_cast<uint8_t *>(p_ccb) + off;
        if (*allowed == 0) {
            *allowed = kL2capFcrChanOptBasic;
            wrote_struct = true;
        }
    }
    uint64_t count = slot.forced_basic_count.fetch_add(1, std::memory_order_relaxed) + 1;
    LOGI("[%s] l2c_fcr_chk_chan_modes rejected peer modes (orig=0) -> BASIC (1), struct_write=%d (+0x%x), count=%llu",
         stack_label, wrote_struct ? 1 : 0, off, static_cast<unsigned long long>(count));
    return kL2capFcrChanOptBasic;
}

uint8_t fake_qti_l2c_fcr_chk_chan_modes(void *p_ccb) {
    return handleChkChanModes(g_qti_slot, "QTI", p_ccb);
}

uint8_t fake_jni_l2c_fcr_chk_chan_modes(void *p_ccb) {
    return handleChkChanModes(g_jni_slot, "AOSP", p_ccb);
}

bool readFileFully(const std::string &path, std::vector<uint8_t> &out) {
    int fd = open(path.c_str(), O_RDONLY | O_CLOEXEC);
    if (fd < 0) {
        LOGE("open(%s) failed: errno=%d", path.c_str(), errno);
        return false;
    }
    struct stat st{};
    if (fstat(fd, &st) != 0 || st.st_size <= 64) {
        LOGE("fstat(%s) invalid", path.c_str());
        close(fd);
        return false;
    }
    out.resize(static_cast<size_t>(st.st_size));
    size_t total = 0;
    while (total < out.size()) {
        ssize_t n = read(fd, out.data() + total, out.size() - total);
        if (n < 0) {
            if (errno == EINTR) continue;
            close(fd);
            return false;
        }
        if (n == 0) break;
        total += static_cast<size_t>(n);
    }
    close(fd);
    return total == out.size();
}

bool decompressXZ(const uint8_t *input, size_t input_size, std::vector<uint8_t> &output) {
    static std::once_flag crc_once;
    std::call_once(crc_once, []() {
        xz_crc32_init();
#ifdef XZ_USE_CRC64
        xz_crc64_init();
#endif
    });

    struct xz_dec *dec = xz_dec_init(XZ_DYNALLOC, 64U << 20);
    if (!dec) return false;

    struct xz_buf buf{};
    buf.in = input;
    buf.in_pos = 0;
    buf.in_size = input_size;

    output.resize(input_size * 6 + 4096);
    buf.out = output.data();
    buf.out_pos = 0;
    buf.out_size = output.size();

    while (true) {
        enum xz_ret ret = xz_dec_run(dec, &buf);
        if (ret == XZ_STREAM_END) break;
        if (ret != XZ_OK) {
            xz_dec_end(dec);
            return false;
        }
        if (buf.out_pos == buf.out_size) {
            output.resize(output.size() * 2);
            buf.out = output.data();
            buf.out_size = output.size();
        }
    }
    output.resize(buf.out_pos);
    xz_dec_end(dec);
    return true;
}

bool isValidElf64(const std::vector<uint8_t> &elf) {
    if (elf.size() < sizeof(Elf64_Ehdr)) return false;
    const auto *eh = reinterpret_cast<const Elf64_Ehdr *>(elf.data());
    if (memcmp(eh->e_ident, ELFMAG, SELFMAG) != 0) return false;
    if (eh->e_ident[EI_CLASS] != ELFCLASS64) return false;
    if (eh->e_shoff == 0 || eh->e_shnum == 0) return false;
    if (eh->e_shoff + static_cast<uint64_t>(eh->e_shnum) * sizeof(Elf64_Shdr) > elf.size()) return false;
    if (eh->e_shstrndx >= eh->e_shnum) return false;
    return true;
}

SymbolMatch findSymbolInSection(
        const std::vector<uint8_t> &elf,
        const char *sym_sec_name,
        const char *str_sec_name,
        const char *symbol_substring) {
    SymbolMatch match{};
    if (!isValidElf64(elf)) return match;

    const auto *eh = reinterpret_cast<const Elf64_Ehdr *>(elf.data());
    const auto *shdr = reinterpret_cast<const Elf64_Shdr *>(elf.data() + eh->e_shoff);
    const auto &shstr_sec = shdr[eh->e_shstrndx];
    if (shstr_sec.sh_offset + shstr_sec.sh_size > elf.size()) return match;
    const char *shstr = reinterpret_cast<const char *>(elf.data() + shstr_sec.sh_offset);

    const Elf64_Shdr *symtab = nullptr;
    const Elf64_Shdr *strtab = nullptr;
    for (int i = 0; i < eh->e_shnum; ++i) {
        if (shdr[i].sh_name >= shstr_sec.sh_size) continue;
        const char *secname = shstr + shdr[i].sh_name;
        if (strcmp(secname, sym_sec_name) == 0) symtab = &shdr[i];
        if (strcmp(secname, str_sec_name) == 0) strtab = &shdr[i];
    }
    if (!symtab || !strtab) return match;
    if (symtab->sh_offset + symtab->sh_size > elf.size()) return match;
    if (strtab->sh_offset + strtab->sh_size > elf.size()) return match;

    const auto *symbols = reinterpret_cast<const Elf64_Sym *>(elf.data() + symtab->sh_offset);
    const char *strings = reinterpret_cast<const char *>(elf.data() + strtab->sh_offset);
    size_t count = symtab->sh_size / sizeof(Elf64_Sym);

    for (size_t i = 0; i < count; ++i) {
        if (symbols[i].st_name >= strtab->sh_size) continue;
        if (ELF64_ST_TYPE(symbols[i].st_info) != STT_FUNC || symbols[i].st_value == 0) continue;
        const char *name = strings + symbols[i].st_name;
        if (strstr(name, symbol_substring) != nullptr) {
            match.value = symbols[i].st_value;
            match.size = symbols[i].st_size;
            LOGI("Matched %s in %s @ vaddr=0x%llx (size=%llu)",
                 name, sym_sec_name,
                 static_cast<unsigned long long>(match.value),
                 static_cast<unsigned long long>(match.size));
            return match;
        }
    }
    return match;
}

SymbolMatch resolveChkSymbol(const std::vector<uint8_t> &elf) {
    // 1. Direct .symtab (unstripped builds)
    SymbolMatch match = findSymbolInSection(elf, ".symtab", ".strtab", "l2c_fcr_chk_chan_modes");
    if (match.value != 0) return match;

    // 2. XZ-compressed .gnu_debugdata (standard AOSP & Qualcomm production builds)
    if (isValidElf64(elf)) {
        const auto *eh = reinterpret_cast<const Elf64_Ehdr *>(elf.data());
        const auto *shdr = reinterpret_cast<const Elf64_Shdr *>(elf.data() + eh->e_shoff);
        const auto &shstr_sec = shdr[eh->e_shstrndx];
        if (shstr_sec.sh_offset + shstr_sec.sh_size <= elf.size()) {
            const char *shstr = reinterpret_cast<const char *>(elf.data() + shstr_sec.sh_offset);
            for (int i = 0; i < eh->e_shnum; ++i) {
                if (shdr[i].sh_name >= shstr_sec.sh_size) continue;
                if (strcmp(shstr + shdr[i].sh_name, ".gnu_debugdata") == 0) {
                    if (shdr[i].sh_offset + shdr[i].sh_size <= elf.size()) {
                        std::vector<uint8_t> decompressed;
                        if (decompressXZ(elf.data() + shdr[i].sh_offset, shdr[i].sh_size, decompressed)) {
                            match = findSymbolInSection(decompressed, ".symtab", ".strtab", "l2c_fcr_chk_chan_modes");
                            if (match.value != 0) return match;
                        } else {
                            LOGW("Failed to decompress .gnu_debugdata");
                        }
                    }
                    break;
                }
            }
        }
    }

    // 3. Fallback .dynsym
    return findSymbolInSection(elf, ".dynsym", ".dynstr", "l2c_fcr_chk_chan_modes");
}

struct ModuleMapping {
    std::string path;
    uintptr_t load_bias = 0;
    bool found = false;
};

ModuleMapping locateModuleInMaps(const char *libname, const std::vector<uint8_t> *elf_opt) {
    ModuleMapping result{};
    FILE *fp = fopen("/proc/self/maps", "r");
    if (!fp) return result;

    uintptr_t first_base = 0;
    uintptr_t exec_start = 0;
    uint64_t exec_file_off = 0;

    char line[1024];
    while (fgets(line, sizeof(line), fp)) {
        if (strstr(line, libname) == nullptr) continue;

        unsigned long long start = 0, end = 0, offset = 0;
        char perms[8] = {0};
        if (sscanf(line, "%llx-%llx %7s %llx", &start, &end, perms, &offset) < 4) continue;

        const char *slash = strchr(line, '/');
        if (slash && result.path.empty()) {
            result.path = slash;
            while (!result.path.empty() && (result.path.back() == '\n' || result.path.back() == '\r')) {
                result.path.pop_back();
            }
        }
        if (first_base == 0 || offset == 0) {
            if (first_base == 0) first_base = static_cast<uintptr_t>(start);
            if (offset == 0) first_base = static_cast<uintptr_t>(start);
        }
        if (strchr(perms, 'x') != nullptr && exec_start == 0) {
            exec_start = static_cast<uintptr_t>(start);
            exec_file_off = offset;
        }
    }
    fclose(fp);

    if (result.path.empty() || first_base == 0) return result;

    result.load_bias = first_base;
    // Compute exact ELF load_bias from executable PT_LOAD when ELF headers are available.
    if (elf_opt && elf_opt->size() >= sizeof(Elf64_Ehdr) && exec_start != 0) {
        const auto *eh = reinterpret_cast<const Elf64_Ehdr *>(elf_opt->data());
        if (eh->e_phoff != 0 &&
            eh->e_phoff + static_cast<uint64_t>(eh->e_phnum) * sizeof(Elf64_Phdr) <= elf_opt->size()) {
            const auto *phdr = reinterpret_cast<const Elf64_Phdr *>(elf_opt->data() + eh->e_phoff);
            for (int i = 0; i < eh->e_phnum; ++i) {
                if (phdr[i].p_type != PT_LOAD || (phdr[i].p_flags & PF_X) == 0) continue;
                if (exec_file_off >= phdr[i].p_offset &&
                    exec_file_off < phdr[i].p_offset + phdr[i].p_filesz) {
                    uint64_t vaddr_at_map = phdr[i].p_vaddr + (exec_file_off - phdr[i].p_offset);
                    result.load_bias = static_cast<uintptr_t>(exec_start - vaddr_at_map);
                    break;
                }
            }
        }
    }

    result.found = true;
    return result;
}

bool hookBluetoothStack(const char *libname, StackHookSlot &slot, void *replacement_fn) {
    std::lock_guard<std::mutex> lock(g_hook_mutex);
    if (slot.hooked.load(std::memory_order_relaxed)) {
        return true;
    }
    if (!g_hook_func) {
        LOGW("LSPosed native hook_func unavailable when trying to hook %s", libname);
        return false;
    }

    ModuleMapping initial = locateModuleInMaps(libname, nullptr);
    if (!initial.found) {
        return false;
    }

    std::vector<uint8_t> elf;
    if (!readFileFully(initial.path, elf)) {
        LOGE("Failed to read %s", initial.path.c_str());
        return false;
    }

    SymbolMatch sym = resolveChkSymbol(elf);
    if (sym.value == 0) {
        LOGW("Symbol l2c_fcr_chk_chan_modes not found in %s", initial.path.c_str());
        return false;
    }

    ModuleMapping exact = locateModuleInMaps(libname, &elf);
    uintptr_t bias = exact.found ? exact.load_bias : initial.load_bias;
    auto *target = reinterpret_cast<void *>(bias + static_cast<uintptr_t>(sym.value));

    size_t max_insns = 64;
    if (sym.size >= 4) {
        size_t sym_insns = static_cast<size_t>(sym.size / 4);
        if (sym_insns < max_insns) max_insns = sym_insns;
    }
    int off = deriveAllowedModesOffset(reinterpret_cast<const uint32_t *>(target), max_insns);
    slot.allowed_modes_offset.store(off, std::memory_order_relaxed);

    int rc = g_hook_func(target, replacement_fn, reinterpret_cast<void **>(&slot.original_fn));
    if (rc != 0) {
        LOGE("hook_func(%s @ %p) failed with rc=%d", libname, target, rc);
        return false;
    }

    slot.hooked.store(true, std::memory_order_release);
    LOGI("Hooked %s::l2c_fcr_chk_chan_modes @ %p (bias=0x%lx, allowed_modes_off=0x%x)",
         libname, target, static_cast<unsigned long>(bias), off);
    return true;
}

void tryHookLoadedStacks() {
    hookBluetoothStack("libbluetooth_qti.so", g_qti_slot, reinterpret_cast<void *>(fake_qti_l2c_fcr_chk_chan_modes));
    hookBluetoothStack("libbluetooth_jni.so", g_jni_slot, reinterpret_cast<void *>(fake_jni_l2c_fcr_chk_chan_modes));
}

void onLibraryLoaded(const char *name, void *) {
    if (!name) return;
    if (strstr(name, "libbluetooth_qti.so") != nullptr) {
        LOGI("on_library_loaded: %s", name);
        hookBluetoothStack("libbluetooth_qti.so", g_qti_slot, reinterpret_cast<void *>(fake_qti_l2c_fcr_chk_chan_modes));
    }
    if (strstr(name, "libbluetooth_jni.so") != nullptr) {
        LOGI("on_library_loaded: %s", name);
        hookBluetoothStack("libbluetooth_jni.so", g_jni_slot, reinterpret_cast<void *>(fake_jni_l2c_fcr_chk_chan_modes));
    }
}

} // namespace

extern "C" [[gnu::visibility("default")]] [[gnu::used]]
NativeOnModuleLoaded native_init(const NativeAPIEntries *entries) {
    if (entries && entries->hook_func) {
        g_hook_func = reinterpret_cast<HookFunType>(entries->hook_func);
        LOGI("PodTide native_init ready (API v%u) — scanning loaded Bluetooth stacks", entries->version);
        tryHookLoadedStacks();
    } else {
        LOGE("PodTide native_init received null hook_func");
    }
    return onLibraryLoaded;
}

extern "C" [[gnu::visibility("default")]]
JNIEXPORT jboolean JNICALL
Java_eu_darken_capod_xposed_PodTideNativeHook_ensureHooked(JNIEnv *, jclass) {
    tryHookLoadedStacks();
    bool ok = g_qti_slot.hooked.load(std::memory_order_acquire) ||
              g_jni_slot.hooked.load(std::memory_order_acquire);
    return ok ? JNI_TRUE : JNI_FALSE;
}
