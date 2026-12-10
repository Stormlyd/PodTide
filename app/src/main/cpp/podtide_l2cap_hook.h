/*
 * PodTide - AirPods companion for Android
 * SPDX-License-Identifier: GPL-3.0-or-later
 *
 * Minimal LSPosed native hook interface for permitting L2CAP Basic Mode on
 * AirPods AAP (PSM 0x1001) across Qualcomm (libbluetooth_qti.so) and AOSP
 * (libbluetooth_jni.so) Bluetooth stacks.
 *
 * Deliberately omits Apple Vendor ID spoofing (BTA_DmSetLocalDiRecord) to
 * avoid 40-second ACL disconnects on AirPods firmware 9A348+ / 9B47.
 */

#pragma once
#include <cstdint>

typedef int (*HookFunType)(void *func, void *replace, void **backup);

typedef void (*NativeOnModuleLoaded)(const char *name, void *handle);

typedef struct {
    uint32_t version;
    void *hook_func;
    void *unhook_func;
} NativeAPIEntries;

typedef NativeOnModuleLoaded (*NativeInit)(const NativeAPIEntries *entries);
