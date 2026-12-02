// The Android app's door to Razorpay. Three actions, each for the signed-in member only:
//
//   create  { product }                      → a Razorpay order (or, for Pro, a subscription)
//                                              at the price in app.price_list, never the app's.
//   verify  { orderId | subscriptionId,      → checks checkout's signature with the secret key,
//             paymentId, signature }           asks Razorpay the payment really went through
//                                              for the right amount, then grants it.
//   cancel  { now?: boolean }                → stops Pro renewing (at the end of the paid
//                                              period, or now when the account is being deleted).
//
// The app only shows a purchase as done once `verify` answers, so nothing can be granted from
// the phone alone. The razorpay-webhook function grants the same payment if the app never gets
// to `verify` (closed mid-payment, no network).

import {
  applyOrderPayment,
  applySubscription,
  caller,
  checkoutSignatureOk,
  db,
  ensureCaptured,
  env,
  isLive,
  json,
  planIdFor,
  type Product,
  PRODUCTS,
  razorpay,
  type RzpPayment,
  type RzpSubscription,
  UserError,
} from "../_shared/razorpay.ts";

type Body = {
  action?: string;
  product?: string;
  orderId?: string;
  subscriptionId?: string;
  paymentId?: string;
  signature?: string;
  now?: boolean;
};

const ID = /^[A-Za-z0-9_]{6,40}$/;

Deno.serve(async (req) => {
  if (req.method !== "POST") return json({ error: "Method not allowed" }, 405);
  const member = await caller(req);
  if (!member) return json({ error: "Log in again first." }, 401);

  let body: Body;
  try {
    body = await req.json();
  } catch {
    return json({ error: "Bad request" }, 400);
  }

  try {
    switch (body.action) {
      case "create":
        return json(await create(member, body));
      case "verify":
        return json(await verify(member.id, body));
      case "cancel":
        return json(await cancel(member.id, body.now === true));
      default:
        return json({ error: "Bad request" }, 400);
    }
  } catch (e) {
    if (e instanceof UserError) return json({ error: e.message }, e.status);
    console.error("razorpay-checkout", body.action, e);
    return json({ error: "Payments aren't working right now. You haven't been charged twice; try again in a minute." }, 502);
  }
});

async function create(member: { id: string; email?: string }, body: Body) {
  const product = body.product as Product;
  if (!PRODUCTS.includes(product)) throw new UserError("That isn't something StepQ sells.");

  const { data: price, error } = await db().from("price_list")
    .select("product, label, amount_paise, kind, period_months").eq("product", product).single();
  if (error || !price) throw new Error(error?.message ?? "No price");

  const { data: profile } = await db().from("profiles").select("plan").eq("id", member.id).maybeSingle();
  if (!profile) throw new UserError("Finish setting up your profile first.", 409);

  const keyId = env("RAZORPAY_KEY_ID");
  const live = isLive();
  const base = {
    keyId,
    product,
    amountPaise: price.amount_paise as number,
    currency: "INR",
    name: "StepQ",
    description: price.label as string,
    email: member.email ?? null,
  };

  if (price.kind === "subscription") {
    if (profile.plan === "pro") throw new UserError("You're already on StepQ Pro.", 409);
    const planId = planIdFor(product)!;
    const months = price.period_months as number;
    const sub = await razorpay<RzpSubscription>("POST", "/subscriptions", {
      plan_id: planId,
      // Renews for up to ten years; the member can stop it any time.
      total_count: months === 12 ? 10 : 120,
      customer_notify: 1,
      notes: { stepq_user: member.id, product },
    });
    await record(member.id, product, base.amountPaise, null, sub.id, planId, live);
    return { ...base, subscriptionId: sub.id };
  }

  const order = await razorpay<{ id: string }>("POST", "/orders", {
    amount: base.amountPaise,
    currency: "INR",
    receipt: `${product}-${crypto.randomUUID().slice(0, 18)}`,
    notes: { stepq_user: member.id, product },
  });
  await record(member.id, product, base.amountPaise, order.id, null, null, live);
  return { ...base, orderId: order.id };
}

async function record(
  user: string,
  product: Product,
  amount: number,
  orderId: string | null,
  subscriptionId: string | null,
  planId: string | null,
  live: boolean,
) {
  const { error } = await db().rpc("razorpay_record_order", {
    p_user: user,
    p_product: product,
    p_quantity: 1,
    p_amount_paise: amount,
    p_order_id: orderId,
    p_subscription_id: subscriptionId,
    p_plan_id: planId,
    p_live: live,
  });
  if (error) throw new Error(error.message);
}

async function verify(userId: string, body: Body) {
  const { orderId, subscriptionId, paymentId, signature } = body;
  if (!paymentId || !signature || !ID.test(paymentId) || signature.length > 128) {
    throw new UserError("That payment couldn't be read.");
  }
  if (!!orderId === !!subscriptionId || (orderId && !ID.test(orderId)) || (subscriptionId && !ID.test(subscriptionId))) {
    throw new UserError("That payment couldn't be read.");
  }
  if (!(await checkoutSignatureOk({ orderId, subscriptionId, paymentId, signature }))) {
    throw new UserError("We couldn't confirm that payment with Razorpay.", 403);
  }

  // The order or subscription must be this member's.
  const owned = orderId
    ? await db().from("payments").select("user_id").eq("razorpay_order_id", orderId).maybeSingle()
    : await db().from("razorpay_subscriptions").select("user_id").eq("subscription_id", subscriptionId!).maybeSingle();
  if (!owned.data || owned.data.user_id !== userId) throw new UserError("That payment belongs to another StepQ account.", 403);

  // Never trust the phone about the money: ask Razorpay.
  let payment = await razorpay<RzpPayment>("GET", `/payments/${paymentId}`);
  if (orderId && payment.order_id !== orderId) throw new UserError("That payment isn't for this order.", 403);
  payment = await ensureCaptured(payment);
  if (payment.status !== "captured") {
    throw new UserError("Razorpay hasn't confirmed the payment yet. If money left your account, it will show up here shortly.", 202);
  }

  if (orderId) {
    const result = await applyOrderPayment(orderId, payment);
    if (!result) throw new UserError("That order isn't one of ours.", 404);
    return { ok: true, ...result };
  }

  let sub = await razorpay<RzpSubscription>("GET", `/subscriptions/${subscriptionId}`);
  if (!sub.current_end) {
    // The first charge just went through and Razorpay hasn't set the period yet: give the paid
    // period now; the webhook corrects it to Razorpay's date.
    const { data } = await db().from("razorpay_subscriptions").select("product").eq("subscription_id", sub.id).single();
    const days = data?.product === "pro_yearly" ? 365 : 30;
    sub = { ...sub, status: sub.status === "created" || sub.status === "authenticated" ? "active" : sub.status, current_end: Math.floor(Date.now() / 1000) + days * 86400 };
  }
  const plan = await applySubscription(sub, payment);
  return { ok: true, plan, currentEnd: sub.current_end ? new Date(sub.current_end * 1000).toISOString() : null };
}

async function cancel(userId: string, now: boolean) {
  const { data: subs, error } = await db().from("razorpay_subscriptions")
    .select("subscription_id, status").eq("user_id", userId)
    .in("status", ["created", "authenticated", "active", "pending", "paused"]);
  if (error) throw new Error(error.message);
  if (!subs?.length) return { ok: true, cancelled: 0 };
  let plan: string | null | undefined = null;
  for (const s of subs) {
    const updated = await razorpay<RzpSubscription>("POST", `/subscriptions/${s.subscription_id}/cancel`, {
      cancel_at_cycle_end: now || s.status === "created" ? 0 : 1,
    });
    plan = await applySubscription(updated, null, !now && s.status !== "created");
  }
  return { ok: true, cancelled: subs.length, plan };
}
