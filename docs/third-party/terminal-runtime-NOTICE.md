# Embedded terminal runtime packages

The Android host builds the five libraries under `ReTerminal/core`. The launcher and its application resources under `ReTerminal/app` belong to the separate project.

The AArch64 inputs in `ReTerminal/core/main/src/main/embedded-terminal-runtime` are kept as Debian packages. The Gradle task `prepareEmbeddedTerminalRuntime` checks each package before extracting the executable, loaders and shared library. The APK assets use the shared library's SONAME, `libtalloc.so.2`.

| Package | SHA-256 | Copyright link inside the package |
| --- | --- | --- |
| `proot_5.1.107.77_aarch64.deb` | `f2cd07bafbebf625c62931994120d469934a8925a831f6e049bb08f91889a00d` | `../../LICENSES/GPL-2.0.txt` |
| [`libtalloc_2.6.0_aarch64.deb`](https://packages.termux.dev/apt/termux-main/pool/main/libt/libtalloc/libtalloc_2.6.0_aarch64.deb) | `9e1a28ccd53d96cf3f45ee51275f006f642cada4ee551dc38a1a96d4978d753d` | `../../LICENSES/GPL-3.0.txt` |

The links above are the metadata at `usr/share/doc/<package>/copyright` inside each archive. The [Termux AArch64 package index](https://packages.termux.dev/apt/termux-main/dists/stable/main/binary-aarch64/Packages) lists the package filenames and digests. The rolling archive may remove older versions.

For updates, check the package index, refresh the version and digest in `ReTerminal/core/main/build.gradle.kts`, and verify the extracted library's architecture, SONAME and exported symbols against the executable. Run the Android terminal tests and a shell startup check on an ARM64 device.
