# Shadow Coin

Android wrapper for the Shadow Coin web app. The app itself is `app/src/main/assets/index.html`.

Push to `main` on GitHub and the "Build APK" action builds `BillTrack.apk` and attaches it to a new release.
The signing key is not in the repo: the build restores it from the `KEYSTORE_B64` Actions secret.
