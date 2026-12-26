# Duck Hunt Touch

Independent native Android game edition.

- Package: com.duckhunt.touch
- Gradle module: :nativeGame
- No Libretro, FCEUmm, JNI, emulator core or NES ROM.
- Game rules, drawing, targets, collision, touch aiming and one-tap shooting are implemented in Kotlin/Canvas.
- This is a clean-room implementation, not Nintendo's original C source and not a decompilation of the commercial ROM.

Tap Game A, Game B or Clay Shooting once to start. Move a finger to aim and tap once to shoot. Tap the pause icon in the upper-right corner to pause or resume.

Optional controllers: D-pad to navigate/aim, A or Start to confirm, analog stick to aim, A/B/R1/R2 or analog triggers to shoot.

The release APK is signed with its own key. Add the repository Actions secret DUCK_HUNT_TOUCH_SIGNING_BUNDLE using the Base64 content in the supplied signing-secret text file. Keep the signing bundle safe; future updates must use the same key.
