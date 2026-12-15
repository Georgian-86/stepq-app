// Google Play real-time developer notifications, pushed by Cloud Pub/Sub: Google calls this when
// a StepQ Pro subscription renews, is cancelled, goes on hold, expires or is refunded, and when a
// one-time purchase is refunded, so Pro and credits stay right even if the app is never opened.
//
// Set it up once (see docs/PLAY_BILLING.md): a Pub/Sub topic that Play publishes to, and a push
// subscription to https://<project>.supabase.co/functions/v1/play-notifications?secret=<PLAY_RTDN_SECRET>.
// Deploy with --no-verify-jwt: Pub/Sub can't send a Supabase token, so the secret in the URL is
// checked instead, and every change is re-read from Google's API rather than trusted from the body.

import { applySubscription, db, env, json, PACKAGE } from "../_shared/googleplay.ts";

type Notification = {
  packageName?: string;
  subscriptionNotification?: { notificationType: number; purchaseToken: string; subscriptionId: string };
  voidedPurchaseNotification?: { purchaseToken: string; orderId: string; productType: number };
  oneTimeProductNotification?: unknown;
  testNotification?: unknown;
};

function sameText(a: string, b: string): boolean {
  if (a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i++) diff |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return diff === 0;
}

Deno.serve(async (req) => {
  if (req.method !== "POST") return json({ error: "Method not allowed" }, 405);
  const secret = new URL(req.url).searchParams.get("secret") ?? "";
  if (!sameText(secret, env("PLAY_RTDN_SECRET"))) return json({ error: "Forbidden" }, 403);

  let note: Notification;
  try {
    const body = await req.json();
    note = JSON.parse(atob(body?.message?.data ?? ""));
  } catch {
    return json({ ok: true, skipped: "unreadable" }); // 2xx: retrying won't help
  }
  if (note.packageName && note.packageName !== PACKAGE) return json({ ok: true, skipped: "other app" });

  try {
    const s = note.subscriptionNotification;
    if (s?.purchaseToken) {
      // 12 = SUBSCRIPTION_REVOKED (refunded): Pro ends now. Otherwise Google's current answer decides.
      await applySubscription(null, s.purchaseToken, s.notificationType === 12);
      return json({ ok: true });
    }
    const v = note.voidedPurchaseNotification;
    if (v?.purchaseToken) {
      if (v.productType === 1) {
        // A subscription refunded or charged back: Pro from it ends now.
        const { error } = await db().rpc("play_revoke_subscription", { p_token: v.purchaseToken });
        if (error) throw new Error(`play_revoke_subscription: ${error.message}`);
      } else {
        const { error } = await db().rpc("play_mark_purchase_refunded", { p_token: v.purchaseToken });
        if (error) throw new Error(`play_mark_purchase_refunded: ${error.message}`);
      }
      return json({ ok: true });
    }
    return json({ ok: true }); // test and one-time product notifications: the app reports those
  } catch (e) {
    console.error("play-notifications", e);
    // Non-2xx: Pub/Sub retries later, which is what we want for a temporary failure.
    return json({ error: "Not processed" }, 500);
  }
});
