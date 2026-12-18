linecherTV - text-only Android TV launcher

BUILD
1. Android Studio: File > Open > select this folder (the one with settings.gradle.kts).
   Let Gradle sync (it downloads Gradle 8.9 and the dependencies).
2. Run it on the TV: enable developer options + network debugging on the TV,
   `adb connect <tv-ip>` and pick the TV in Android Studio's device list.
   For daily use, install the release variant (Build Variants > release).
3. On the TV, set linecherTV as the default home app.

FIRST RUN (setup)
  1. "How many apps?"  Up/Down (or number keys 1-9), OK to confirm.
  2. Pick that many apps from the list of installed apps, one by one.
  3. Optional twinkling star background (ON/OFF, live preview), then Finish.

HOME SCREEN
  Up/Down      move
  OK           launch the app
  Hold OK      menu: Change app / Move up / Move down / Redo setup / Cancel
  Home         jump back to the top
  Back         does nothing (closes menu/picker if open)
