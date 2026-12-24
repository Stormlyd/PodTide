# Third-party source notices

PodBridge is an independent derivative Android companion app, based on CAPod (https://github.com/d4rken-org/capod), with protocol work informed by LibrePods (https://github.com/librepods-org/librepods).

CAPod source: copyright its contributors; GPL version 3. Excluded upstream assets are not covered by this source grant and are replaced where applicable.

LibrePods source: Copyright (C) 2025 LibrePods contributors; GPL version 3 or later. Pinned research snapshot: 89356c08cea3db0b6b54792d9329d09a87cc85fa.

Original source headers are retained. PodBridge is not an official release of either upstream project. AirPods and related product names belong to their respective owners.

The native Apple web SRP primitive in `findmy/core/auth` is adapted from these MIT-licensed references:

- PyiCloud, Copyright (c) 2025 The PyiCloud Authors. Pinned timlaing/pyicloud commit `2d3d137e17cdd06e4e58a4d0e0e400dccb31b08f` (`srp_password.py` and `base.py` sign-in protocol). License: [app/src/main/assets/licenses/pyicloud-MIT.txt](app/src/main/assets/licenses/pyicloud-MIT.txt). Source: https://github.com/timlaing/pyicloud/tree/2d3d137e17cdd06e4e58a4d0e0e400dccb31b08f
- python-srp 1.0.22, Copyright (c) 2012 Tom Cocagne. Pure-Python `srp/_pysrp.py` reference for the SRP group, padding and proofs. License: [app/src/main/assets/licenses/pysrp-MIT.txt](app/src/main/assets/licenses/pysrp-MIT.txt). Source: https://pypi.org/project/srp/1.0.22/ ; wheel SHA256 `35aa8af053285a35683eb37182dcb2e46dbd85c7075d28e139f200d6bf16ea43`.

The independent synthetic compatibility fixture records the pinned source hashes and contains no real account information. The complete MIT texts are included as app assets for future APK packaging. No upstream account SDK or Python runtime is bundled in the Android application.

Google Material Icons: Copyright Google LLC, licensed under the Apache License 2.0. License: [app/src/main/assets/licenses/material-icons-Apache-2.0.txt](app/src/main/assets/licenses/material-icons-Apache-2.0.txt). Source: https://github.com/google/material-design-icons

XZ Embedded (`app/src/main/cpp/xz`): Public Domain / CC0 by Lasse Collin and Igor Pavlov, used solely for read-only `.gnu_debugdata` ELF mini-debuginfo symbol resolution. Source: https://tukaani.org/xz/embedded.html

libxposed (`io.github.libxposed:api` and `io.github.libxposed:service`): Licensed under the Apache License 2.0. Source: https://github.com/libxposed

AndroidHiddenApiBypass (`org.lsposed.hiddenapibypass:hiddenapibypass`): Licensed under the Apache License 2.0. Source: https://github.com/LSPosed/AndroidHiddenApiBypass
