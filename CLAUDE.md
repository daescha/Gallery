# Personal Gallery build

- This is a personal build; changes never go upstream as PRs.
- In Termux on the phone, the build runs in GitHub Actions: commit on main, `git push origin main`, then run `gallery-update` to wait for the build and open the installer.
- On the PC, build with `./gradlew :app:assembleFossDebug` and install with `adb install -r app/build/outputs/apk/foss/debug/*.apk`.
