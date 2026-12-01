DeckPad for Android (native app) - build your own APK

This is a normal Android Studio project. It has no WebView and does not use Chrome.
It talks to the DeckPad program on your PC (v6 or later) over Wi-Fi or a USB cable.

BUILD THE APK - option A: Android Studio (free, android.com/studio)
 1. File > Open > choose this DeckPadAndroid folder. Let it finish syncing (it downloads Gradle and the SDK parts it needs).
 2. Build > Build Bundle(s) / APK(s) > Build APK(s).
 3. Click "locate" in the popup. The file is app\build\outputs\apk\debug\app-debug.apk

BUILD THE APK - option B: no install, in the cloud (GitHub)
 1. Create a free GitHub account and a new repository, then upload the contents of this folder (including the .github folder).
 2. Open the Actions tab > "Build APK" > the finished run > download the "DeckPad-apk" artifact (a zip containing app-debug.apk).

INSTALL ON THE TABLET
 1. Copy app-debug.apk to the tablet (USB cable, Drive, email...).
 2. Open it in the Files app. Android will ask you to allow installs from that app: allow it.
 3. If Play Protect warns that the app is unrecognized, choose "Install anyway". It is signed with a debug key because it is your own build.

USE IT
 1. On the PC, open DeckPad and click "Copy link". Send that link to the tablet (or type it).
 2. Open DeckPad on the tablet, paste the link, tap Connect. It remembers the link and reconnects every launch.
    USB cable: pick the localhost link in DeckPad (needs the adb setup from the PC README) and paste that one.
 3. Drag the Size slider at the top to make the buttons smaller or larger. The number of columns adjusts to fit the screen
    and the setting is remembered. (The "Columns" setting in the PC app is ignored here; the slider decides.)
 4. Button changes you make on the PC appear on the tablet within a few seconds. Reload forces a refresh; Settings changes the PC link.

NOTES
 - Custom icon images show up as PNG, JPG, GIF, WEBP or BMP. SVG images are not supported in the app (the emoji is shown instead).
   Pillow (installed by Start_DeckPad.bat on the PC) shrinks everything to PNG automatically.
 - DeckPad's "Open on tablet" button still opens the browser. Just launch the DeckPad app from the tablet's home screen instead.
 - The app only talks to the address you pasted, using the secret token in that link. Plain http is used because it stays inside your home network.

PAGES (app version 1.1)
 - The tablet app now shows DeckPad's pages as tabs under the top bar (General, Excel, Word, ...). Tap a tab to switch;
   the app remembers your last page. Page icons and button icons come from the PC, and edits made on the PC appear within seconds.
 - It still works with older DeckPad versions (it then shows a single page).
 - To update: build the APK again (same steps) and install it over the old one. Your saved link is kept as long as you
   install over the top without uninstalling first.
