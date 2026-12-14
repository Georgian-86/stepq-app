# Supabase: app schema

The app's tables live in their own `app` schema in the same Supabase project as stepq.in.
The website's `stepq` schema is untouched and stays out of the public API.

- `migrations/` — SQL to apply, in filename order. Additive and safe to re-run; no data changes.
- `tests/run.sh` — applies the migrations twice to a scratch local Postgres and runs
  `tests/rls_test.sql`, which signs in as different users and checks what row-level security
  allows (own data, friends, groups, strangers, admins, anonymous). CI runs it on every PR.

## Turning it on (owner, once)

Do these in order, in the Supabase dashboard for project `koagkmedvsplbgmltehk`:

1. **SQL editor** → paste `migrations/20261102000000_app_schema.sql` → Run.
   It only creates the `app` schema, its tables, functions and policies.
2. **Project Settings → Data API → Exposed schemas**: add `app`. Leave `stepq` out.
3. **Authentication → Sign In / Providers**: turn **on** "Allow new users to sign up".
   Admin access is unaffected: the dashboard only shows data to users in `stepq.admins`,
   and nobody can add themselves there.
4. **Authentication → Providers → Email**: keep "Confirm email" on. The app handles it:
   after sign-up it asks the user to confirm, and onboarding resumes on first log-in.
5. Put the anon key in the app's `local.properties` (see the main README).

Undo, if ever needed: remove `app` from Exposed schemas and turn sign-ups off again.

## StepQ Pro (`20261126000000_pro_tier.sql`)

Free vs Pro lives in `app.plan_features`: one row per feature, a Free value and a Pro value
(0/1 for switches, a number for limits, empty for unlimited). Admins change them in the admin
panel ("Pro & limits"), which calls `app.admin_set_feature`; the app reads them with
`app.my_plan()`. Every limit is enforced in Postgres (triggers and security-definer functions),
so an old or modified app can't get around it. Errors carry `hint = 'plan_limit:<key>'` so the
app can show the right sheet.

Admins also make people Pro (`app.admin_set_member`), approve Pro members to host QRuns
(`qrun_host`), post official QRuns (`app.admin_post_qrun`) and mark challenges Pro-only. Every
admin change goes to `app.admin_log`.

The migration also creates the private `avatars` storage bucket (1 MB, JPEG/PNG/WebP). A photo
is readable only by its owner and by people who can see their profile (friends and group mates).
Members also become Pro by paying (Razorpay on Android, the App Store on iOS; see below).

### Round 2 (`20261127100000_pro_tier_round2.sql`)

Free members can't start Community posts (they like and reply), and new posts from anyone whose
plan has `post_approval` (off for Pro by default; Free can't start posts anyway) wait for an admin: only the author sees them
until an admin approves them in the admin panel (`app.admin_review_post`). Replies are never held.
Free members' Insights history is one year.

### Upgrade page

Free members see a full-screen "Upgrade to StepQ Pro" page from every limit sheet and from
Streaks when restores run out. It also pops up on its own when the app opens, at most once
every `upgrade_popup_days` days (admin panel, Free column; 0 turns it off), never on the first
day and never once they've asked for Pro. The perks it lists come from `app.plan_features`.

## Payments with Razorpay (`20261203000000_razorpay_payments.sql`)

Android members pay inside the app with Razorpay's checkout (UPI, cards, net banking, wallets).
The iOS app keeps using the App Store for Pro, as Apple requires.

| What | Price | How it works |
| --- | --- | --- |
| StepQ Pro, monthly | ₹99 a month | Razorpay subscription; Pro lasts while it's paid up |
| StepQ Pro, yearly | ₹899 a year (shown against ₹1,188, 24% off) | Razorpay subscription |
| Host a QRun | Approved hosts: 1 free a month, then ₹99 each | Buys one hosting credit, used when the QRun is posted |
| Restore a streak | The plan's free restores, then ₹10 each | Buys one restore credit, used when restoring |

Prices live in `app.price_list` (admins change the one-time prices from the dashboard; Pro prices
come from the Razorpay plans). Hosting is still for Pro members an admin approved as hosts; their free QRuns a
month are the `free_qruns` limit in "Pro & limits".

**Nothing is granted from the phone.** The `razorpay-checkout` Edge Function creates each order at
the server's price, then checks checkout's signature with the secret key and asks Razorpay that the
payment was captured for the right amount before adding a credit or turning Pro on. The
`razorpay-webhook` function does the same from Razorpay's side (app closed mid-payment, renewals,
failed renewals, cancellations, refunds). The key secret and webhook secret exist only as Supabase
secrets; the app receives the public key id per order.

### Turning it on (owner, once, in test mode first)

**Shortcut:** after step 1 and step 3, `RAZORPAY_KEY_ID=rzp_test_… supabase/scripts/razorpay-setup.sh`
does steps 2 and 4 for you (it asks for the key secret, makes the two plans if they're missing,
sets the secrets and deploys both functions) and prints the webhook URL and secret for step 5.

1. **Razorpay dashboard → switch to Test mode.** Account & Settings → API Keys → generate a test
   key. You get `rzp_test_…` and its secret.
2. **Subscriptions → Plans → Create plan** twice:
   - "StepQ Pro monthly": ₹99, every 1 month. Copy its `plan_…` id.
   - "StepQ Pro yearly": ₹899, every 1 year. Copy its `plan_…` id.
3. **Supabase SQL editor**: run `migrations/20261203000000_razorpay_payments.sql`.
   Optional: Database → Extensions → turn on `pg_cron` *before* running it, so a daily job ends
   Pro whose renewal never came (it's scheduled only when pg_cron is on; re-run the file after
   turning it on).
4. **Secrets and functions** (Supabase CLI, linked to the project):

   ```sh
   supabase secrets set RAZORPAY_KEY_ID=rzp_test_... RAZORPAY_KEY_SECRET=... \
     RAZORPAY_WEBHOOK_SECRET=<any long random string> \
     RAZORPAY_PLAN_PRO_MONTHLY=plan_... RAZORPAY_PLAN_PRO_YEARLY=plan_...
   supabase functions deploy razorpay-checkout
   supabase functions deploy razorpay-webhook --no-verify-jwt
   ```

5. **Razorpay → Account & Settings → Webhooks → Add new webhook**:
   - URL: `https://koagkmedvsplbgmltehk.supabase.co/functions/v1/razorpay-webhook`
   - Secret: the same `RAZORPAY_WEBHOOK_SECRET`
   - Events: `payment.authorized`, `payment.captured`, `payment.failed`, `order.paid`,
     `refund.processed`, `subscription.activated`, `subscription.charged`,
     `subscription.pending`, `subscription.halted`, `subscription.cancelled`,
     `subscription.completed`, `subscription.paused`, `subscription.resumed`.
6. Test on an Android preview build with Razorpay's test UPI id `success@razorpay` or test card
   `4111 1111 1111 1111`. Payments show in the admin dashboard under Payments.

Going live later: repeat steps 1, 2, 4 and 5 in Live mode (live key, live plans, live webhook) and
update the secrets. Payments made with test keys are marked `live = false`.

## Ready for thousands of members (`20261210000000_rls_scale.sql`)

Run it once in the SQL editor. It changes no data and no rules: every policy in the `app` schema
keeps its meaning, but `auth.uid()` in it becomes `(select auth.uid())`, so Postgres works out who
is asking once per query instead of once per row (Supabase's Performance Advisor flags this as
"Auth RLS Initialization Plan"). Safe to re-run.

How the app keeps its load on Supabase small:

- **No database connections from phones.** The app talks to the Data API (PostgREST) over HTTPS,
  which shares one pool of Postgres connections sized for the project's compute. Thousands of
  phones never use up connection slots. The website uses the transaction pooler (port 6543) with
  at most 3 connections per server instance.
- **Home** shows the last screen kept on the phone at once, sends its reads in parallel, reads the
  400-day history once a day and only the last week after that, and reloads at most every two
  minutes when the app is reopened (pull to refresh always reloads).
- **Steps** are uploaded only for days whose numbers changed, at most once a minute while Home is
  open.
- **In the background** the phone reads its step counter every 15 minutes without the network,
  and checks for water reminders, step shares and friend requests every 30 minutes.

## Home banners (`20261214000000_home_banners.sql`)

The swipeable banners on the app's Home screen live in `app.home_banners`. Admins add, edit,
reorder, switch off and delete them in the admin panel ("Home banners"), through
`app.admin_save_banner` and `app.admin_delete_banner` (admins only, logged to `app.admin_log`).
Members read only the banners that are switched on. A banner's link is a web page
(`https://...`) or an app screen: `stepq://challenges`, `stepq://friends`, `stepq://streaks`,
`stepq://selfie`. The migration adds the five banners the app shipped with; until it is run,
the app shows those same five built in.
