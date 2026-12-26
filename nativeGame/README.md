# Duck Hunt Native - original 6502 static recompilation for Android

This module replaces the earlier generic Kotlin/Canvas prototype. It builds from the real Duck Hunt NES program using DuckHuntNESRecomp and NESRecomp.

1. CI checks out DuckHuntNESRecomp and its pinned submodules.
2. It builds the host-side NESRecomp compiler.
3. NESRecomp translates the actual 6502 game program from the supplied ROM into generated native C.
4. The generated game program and NES cycle runtime are compiled into libmain.so with the Android NDK.
5. SDL2 supplies Android video, audio, touch and controller integration. The SDL activity installs the supplied ROM in private app storage and passes its path to the recompiled runtime to initialise the cartridge machine and verify the image identity.

This is a static recompilation, not a conventional Libretro/FCEUmm emulator APK. The NES machine runtime still supplies PPU/APU/Zapper hardware services; the original game program is translated to native C ahead of time.

Touch movement supplies the coordinates for the original Zapper path; a tap presses and releases the trigger. SDL Android also provides Bluetooth and USB-OTG gamepad events.

The Android host deliberately skips desktop mod-catalog initialization because this APK ships without the desktop mod launcher or mod packages. Native startup diagnostics are stored in the app-private `files/nesrecomp/diagnostics` folder. The Android CI workflow launches the x86_64 build in an emulator and requires a completed first NES frame before uploading the APK.

Package ID: com.duckhunt.touch  
Version: 1.1.2  
ABI: arm64-v8a

Licensing: DuckHuntNESRecomp/NESRecomp uses PolyForm Noncommercial terms and additional permissions; SDL2 retains its zlib license. These terms do not grant rights to Nintendo's game or ROM. The build uses the ROM already supplied in this repository. Do not distribute the ROM or APK commercially without the necessary rights.
