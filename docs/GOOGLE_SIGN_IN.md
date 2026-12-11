# Google sign-in setup

The app uses Android Credential Manager to get a Google ID token, then signs in to Supabase
with it (`signInWith(IDToken)`, with a nonce). Three things must line up: a Google Cloud
**Web** client (its ID goes in the app and in Supabase), a Google Cloud **Android** client
(package + signing SHA-1), and the Google provider in Supabase.

## 1. Google Cloud (console.cloud.google.com)

1. Pick or create a project, e.g. "StepQ".
2. **APIs & Services → OAuth consent screen** (Google Auth Platform → Branding/Audience):
   app name StepQ, support email, audience **External**. Add your own Google account as a
   test user while the app is in testing.
3. **Clients → Create client → Web application**, name "StepQ Supabase".
   Authorized redirect URI: `https://koagkmedvsplbgmltehk.supabase.co/auth/v1/callback`.
   Copy the **Client ID** and **Client secret**.
4. **Clients → Create client → Android**, name "StepQ Android (debug)".
   - Package name: `in.stepq.app`
   - SHA-1: `C5:13:1B:F1:20:22:2E:F7:AE:E3:BB:C0:C7:F1:52:5F:69:11:4E:80`
     (the shared debug key in `app/keystore/debug.keystore`, used by every preview APK).
   Later, add Android clients for the Play build (see "Play builds" below).

## Play builds (Play App Signing, quantum-ready signing)

Play re-signs the app, so the Play build needs its own Android client. StepQ uses
**quantum-ready signing**: the Classical and Post-quantum SHA-1 buttons in Play Console are *not*
the key that signs the app on today's phones. That's the **deployment** certificate, whose SHA-1
isn't shown on the page:

1. Play Console → Protected with Play → Play Store protection → **Manage Play app signing** →
   **Download certificates**.
2. `openssl x509 -inform der -in deployment_cert.der -noout -fingerprint -sha1`
   (or `keytool -printcert -file deployment_cert.der`).
3. Google Cloud → Clients → Create client → Android, package `in.stepq.app`, that SHA-1.

Current deployment SHA-1: `F5:56:F4:08:98:BC:F3:CC:E6:F0:97:CA:AC:BE:57:D2:B5:84:6F:8C`.
Register the Classical, Post-quantum and upload key SHA-1s too. Without the deployment one,
the account picker opens and then drops back to the log-in screen.

## 2. Supabase (project koagkmedvsplbgmltehk)

**Authentication → Sign In / Providers → Google**: enable it, paste the Web **Client ID** and
**Client secret**, leave "Skip nonce check" off, save.

## 3. The app

The Web client ID is public. Set it as `GOOGLE_WEB_CLIENT_ID` in `local.properties` locally, and
as a repo **variable** `GOOGLE_WEB_CLIENT_ID` (Settings → Secrets and variables → Actions →
Variables) for CI preview APKs. Never put the client secret in the app.

## Email confirmation links

Sign-up confirmation emails redirect to `stepq://auth-callback`, which opens the app and
signs the user in. In Supabase → Authentication → URL Configuration, add
`stepq://auth-callback` under **Redirect URLs**. Without it Supabase falls back to the
Site URL (by default `http://localhost:3000`), which shows "site can't be reached" on a
phone. The email still counts as confirmed in that case, so the user can log in.

## "No credentials available" on Google sign-in

The app first tries the quick account sheet and then the full "Sign in with Google" screen.
If both report no credentials, check in Google Cloud (same project as the Web client):

- An **Android** OAuth client exists with package `in.stepq.app` and the signing key's SHA-1.
- Under **Audience**, the app is published, or your Google account is listed as a test user.
