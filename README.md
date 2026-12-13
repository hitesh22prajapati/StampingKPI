# Tool and Die DPR (Android)

Same layout as the web dashboard: Dashboard (Downtime, FTT, Rejection cost/vehicle — Day + MTD with daily charts and target lines, MTD scrap by part), Entry (daily figures, scrap panels) and Masters (part price master, targets). Data is stored offline on the phone.

## Build the APK — option A: Android Studio (PC)
1. Unzip, then File > Open the `StampingKPI` folder. Let Gradle sync finish.
2. Build > Build App Bundle(s) / APK(s) > Build APK(s).
3. APK: `app/build/outputs/apk/debug/app-debug.apk`. Copy it to the phone and install.

## Build the APK — option B: GitHub (no PC needed)
1. Create a new GitHub repository and upload all these files (keep the `.github` folder).
2. Open the Actions tab; the "Build APK" workflow runs on every push (or press "Run workflow").
3. When it finishes, download `ToolAndDieDPR-apk` from the run's Artifacts and install it.

The release APK is signed with the debug key, so it installs directly (allow "Install unknown apps").
