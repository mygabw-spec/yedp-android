YEDP ANDROID APP  (Android 10 or newer, tested target: Samsung Galaxy A31)
===========================================================================

WHAT IT DOES
  - Full-screen YEDP portal, own icon, no browser bar.
  - Finds the server by itself. Order: last known address -> search the phone's own Wi-Fi
    (every address on the network, looks for the YEDP gateway) -> ask you to type an address.
    So when the computer gets a new IP on another network, just connect the phone to the same
    Wi-Fi (or the computer's hotspot) and open the app.
  - Accepts the server's certificate whatever IP it has, but ONLY your own certificate
    (pinned by its public-key fingerprint, see app/src/main/assets/server_pins.txt).
  - Camera for Omang photos (take a photo or pick a file), live camera scan, file downloads
    (saved to Downloads/YEDP), back button, external links open in the browser.

BUILD THE APK  (pick one)
  A) Android Studio (Mac):  File > Open > this folder. Wait for Gradle sync.
     Build > Build Bundle(s) / APK(s) > Build APK(s).  Click "locate":  app-debug.apk
  B) GitHub (no install): create a free repo, upload this folder, open Actions > "Build YEDP APK" > Run.
     Download "YEDP-apk" from the finished run.

INSTALL ON THE PHONE
  Send app-debug.apk to the phone, tap it, allow "Install unknown apps" for that app when asked.

SERVER SIDE (copy into your YEDF folder, replacing the same files)
  server-patches/js/app.js              -> hides the web "Install" pop-up inside the app
  server-patches/js/secure_download.js  -> lets protected downloads save to the phone
  Apache must be serving https on port 443 with the certificate from YEDP-certs (yedp-fullchain.crt + yedp-server.key).
  The phone does NOT need the CA certificate installed for the app. (Chrome still does.)

IF THE CERTIFICATE KEY EVER CHANGES
  Compute the new pin on the server and add a line to app/src/main/assets/server_pins.txt, then rebuild:
    openssl x509 -in yedp-server.crt -noout -pubkey | openssl pkey -pubin -outform DER | openssl dgst -sha256 -binary | base64
    (line format:  sha256/THE_RESULT)
  A normal certificate from a real domain (Let's Encrypt) needs no pin.

LIMITS
  - The phone and the computer must be on the same network (no "client isolation" on the router),
    OR use a domain/tunnel address typed once under "Enter server address".
  - Network search covers the phone's own /24 (e.g. 192.168.0.1-254).
  - The debug APK is signed with a debug key. For the Play Store you need a release key and a public HTTPS domain.
