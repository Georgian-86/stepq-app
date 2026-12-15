# Google Play Billing setup

The app sells four products through Google Play. Their ids must match exactly:

| Product id | Type | Price (India) | What it gives |
|---|---|---|---|
| `pro_monthly` | Subscription, one base plan `monthly` (auto-renewing, 1 month) | ₹99 | Pro |
| `pro_yearly` | Subscription, one base plan `yearly` (auto-renewing, 1 year) | ₹899 | Pro |
| `qrun_hosting` | One-time product (consumable) | ₹99 | 1 QRun hosting credit |
| `streak_restore` | One-time product (consumable) | ₹10 | 1 streak restore |

How it fits together:
1. The app buys with Play Billing and tags the purchase with the member's user id.
2. It sends the purchase token to the `play-verify` function, which asks Google whether the
   purchase is real, checks that it belongs to this member, grants it in the database
   (`app.play_apply_subscription` / `app.play_grant_purchase`), then acknowledges or consumes it.
   Purchases not acknowledged within 3 days are refunded by Google, and the app retries any
   unfinished one at start-up.
3. Google tells the `play-notifications` function about renewals, cancellations, expiries and
   refunds, so Pro stays correct without the app being opened.

Pro bought on Google Play shows `pro_source = 'google_play'`; members cancel it in the Play Store.

## One-time setup

### Play Console
1. **Monetize → Payments profile**: set up the merchant account (bank, tax details).
2. Upload a build that contains Play Billing (1.0.4 or later) to any testing track. Play won't
   let you create products until a build with the billing permission is uploaded.
3. **Monetize → Products → Subscriptions**: create `pro_monthly` and `pro_yearly`, each with
   the base plan above, and activate them.
4. **Monetize → Products → One-time products**: create `qrun_hosting` and `streak_restore`
   and activate them.
5. **Setup → License testing**: add your testers' Gmail addresses so they buy with test cards
   and are never charged.

### Google Cloud service account (lets the functions ask Google about purchases)
1. In Google Cloud (the project linked to Play Console, or a new one), enable the
   **Google Play Android Developer API**.
2. Create a service account and a **JSON key** for it. Keep the file private.
3. In Play Console → **Users and permissions → Invite new users**, add the service account's
   email with app access to StepQ and the permissions **View financial data** and
   **Manage orders and subscriptions**.
4. In Supabase → **Edge Functions → Secrets**, add `GOOGLE_PLAY_SERVICE_ACCOUNT` with the whole
   JSON key file as its value. Never paste the key anywhere else.

### Real-time notifications
1. In Supabase secrets, add `PLAY_RTDN_SECRET`: any long random string.
2. In Google Cloud → **Pub/Sub**, create a topic (e.g. `play-billing`) and grant
   `google-play-developer-notifications@system.gserviceaccount.com` the **Pub/Sub Publisher** role on it.
3. Create a **push** subscription on that topic with endpoint
   `https://<project-ref>.supabase.co/functions/v1/play-notifications?secret=<PLAY_RTDN_SECRET>`.
4. In Play Console → **Monetize → Monetization setup**, paste the topic name
   (`projects/<gcp-project>/topics/play-billing`) and press **Send test notification**.

### Database and functions
```
supabase db push                                    # runs 20261215000000_google_play_billing.sql
supabase functions deploy play-verify
supabase functions deploy play-notifications --no-verify-jwt
```

## Checking it works
With a license tester's account on a test build: buy `pro_monthly` (test subscriptions renew
every few minutes), check Profile shows Pro "from Google Play", then cancel it in the Play Store
and check Pro ends after the test period. Buy a streak restore and check the credit appears.
