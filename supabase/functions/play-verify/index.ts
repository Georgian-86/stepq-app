// Called by the Android app after a Google Play purchase (or when it finds one it hasn't
// reported yet). Asks Google about the purchase token, checks it belongs to this app and to the
// signed-in member, then grants it: Pro for a subscription, a credit for a one-time product.
// The app only shows the purchase as done once this answers, so nothing is granted on the phone.
//
// Body: { "product": "pro_yearly" | "pro_monthly" | "qrun_hosting" | "streak_restore",
//         "purchaseToken": "…" }

import { applySubscription, caller, grantProduct, json, ONE_TIME, SUBSCRIPTIONS, UserError } from "../_shared/googleplay.ts";

Deno.serve(async (req) => {
  if (req.method !== "POST") return json({ error: "Method not allowed" }, 405);
  const userId = await caller(req);
  if (!userId) return json({ error: "Log in again first." }, 401);

  let product: unknown, token: unknown;
  try {
    ({ product, purchaseToken: token } = await req.json());
  } catch { /* handled below */ }
  if (typeof product !== "string" || typeof token !== "string" || token.length < 10 || token.length > 1000) {
    return json({ error: "That purchase couldn't be read. Try again." }, 400);
  }

  try {
    if (SUBSCRIPTIONS.has(product)) {
      const plan = await applySubscription(userId, token);
      return json({ plan });
    }
    if (ONE_TIME.has(product)) {
      const credits = await grantProduct(userId, product, token);
      return json({ credits });
    }
    return json({ error: "That isn't something StepQ sells." }, 400);
  } catch (e) {
    if (e instanceof UserError) return json({ error: e.message }, 403);
    console.error("play-verify", e);
    // 202: the app keeps the purchase and tries again later, so a paid purchase is never lost.
    return json({ error: "We couldn't confirm the purchase with Google Play yet. It will be added shortly." }, 202);
  }
});
