# Snake server (runs on your PC)

Tracks every phone that plays: device name, IP, best score, online/offline, time playing.

## 1. Start it

Install Node.js (nodejs.org), then in this folder:

```
set ADMIN_PASSWORD=choose-a-password      (Windows cmd)
node server.js
```
(On Mac/Linux: `ADMIN_PASSWORD=choose-a-password node server.js`)

Dashboard: http://localhost:3000  (user `admin`, your password). If you don't set ADMIN_PASSWORD, a random one is printed when the server starts.

## 2. Make it reachable from anywhere (not only your Wi-Fi)

Your phones need a public address that points to your PC. The easiest way is a tunnel; no router settings needed.

### Option A: ngrok (free account gives one fixed address)
1. Create a free account at ngrok.com and install ngrok.
2. Run `ngrok config add-authtoken <your token>` once.
3. In your ngrok dashboard, claim your free static domain (looks like `something.ngrok-free.app`).
4. Run `ngrok http --url=something.ngrok-free.app 3000`

### Option B: Cloudflare quick tunnel (no account, but the address changes every restart)
Run `cloudflared tunnel --url http://localhost:3000`. It prints a `https://....trycloudflare.com` address.

## 3. Point the app at it

In `app/build.gradle` change the line:

    buildConfigField "String", "BACKEND_URL", "\"https://something.ngrok-free.app\""

Commit it on GitHub, wait for the build, download and install the new APK.
With Option B you would have to rebuild the APK every time the address changes, so Option A is better.

## Notes
- The PC and the tunnel must be running for devices to show as online.
- "Online" = the app is open on screen and contacted the server in the last 45 seconds.
- "Time playing" = total time the app was open on screen.
- Data is stored in `players.json` next to server.js.
- Keep your dashboard password private: the dashboard shows IP addresses.
