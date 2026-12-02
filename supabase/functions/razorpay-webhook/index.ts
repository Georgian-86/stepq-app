// Razorpay webhooks: Razorpay calls this when a payment is captured or fails, when Pro renews,
// stops or is cancelled, and when a payment is refunded. It grants a payment even if the app
// closed before it could check it, and keeps Pro in step with the subscription.
//
// Add it in Razorpay → Account & Settings → Webhooks with the URL
//   https://<project>.supabase.co/functions/v1/razorpay-webhook
// a secret (also set as RAZORPAY_WEBHOOK_SECRET) and the events listed in supabase/README.md.
// Deploy with --no-verify-jwt: Razorpay can't send a Supabase token, so every request is
// instead checked against Razorpay's signature before anything changes.

import {
  applyOrderPayment,
  applySubscription,
  db,
  ensureCaptured,
  json,
  razorpay,
  type RzpPayment,
  type RzpSubscription,
  webhookSignatureOk,
} from "../_shared/razorpay.ts";

type Event = {
  event: string;
  payload: {
    payment?: { entity: RzpPayment };
    subscription?: { entity: RzpSubscription };
    order?: { entity: { id: string } };
  };
};

Deno.serve(async (req) => {
  if (req.method !== "POST") return json({ error: "Method not allowed" }, 405);
  const raw = await req.text();
  if (raw.length > 200_000) return json({ error: "Too large" }, 413);
  if (!(await webhookSignatureOk(raw, req.headers.get("x-razorpay-signature")))) {
    return json({ error: "Bad signature" }, 401);
  }

  let e: Event;
  try {
    e = JSON.parse(raw);
  } catch {
    return json({ error: "Bad request" }, 400);
  }

  try {
    await handle(e);
    // Every handler is safe to repeat; the log is for the dashboard and for support.
    const eventId = req.headers.get("x-razorpay-event-id");
    if (eventId) await db().rpc("razorpay_first_delivery", { p_event_id: eventId, p_event: e.event });
    return json({ ok: true });
  } catch (err) {
    console.error("razorpay-webhook", e.event, err);
    // A non-2xx answer makes Razorpay retry later, which is what we want for a temporary failure.
    return json({ error: "Not processed" }, 500);
  }
});

async function handle(e: Event) {
  const payment = e.payload.payment?.entity;
  const sub = e.payload.subscription?.entity;

  switch (e.event) {
    case "payment.captured":
    case "order.paid": {
      if (!payment) return;
      const orderId = e.payload.order?.entity.id ?? payment.order_id;
      // Pro charges come as subscription.charged; here only our one-time orders count.
      if (orderId && !payment.invoice_id) await applyOrderPayment(orderId, await ensureCaptured(payment));
      return;
    }
    case "payment.authorized": {
      // Capture it so the money is taken; payment.captured then grants it.
      if (payment && payment.order_id && !payment.invoice_id) await ensureCaptured(payment);
      return;
    }
    case "payment.failed": {
      if (payment?.order_id) {
        await db().rpc("razorpay_mark_failed", {
          p_order_id: payment.order_id,
          p_payment_id: payment.id,
          p_error: payment.error_description ?? "Payment failed",
        });
      }
      return;
    }
    case "refund.processed":
    case "payment.refunded": {
      // Only a full refund takes anything back.
      if (payment && (payment.amount_refunded ?? 0) >= payment.amount) {
        await db().rpc("razorpay_mark_refunded", { p_payment_id: payment.id });
      }
      return;
    }
    default: {
      if (!e.event.startsWith("subscription.") || !sub) return;
      const plan = await applySubscription(sub, e.event === "subscription.charged" ? payment : null);
      if (plan === null && ["active", "authenticated", "pending"].includes(sub.status)) {
        // The member deleted their StepQ account: stop charging them.
        await razorpay("POST", `/subscriptions/${sub.id}/cancel`, { cancel_at_cycle_end: 0 });
      }
    }
  }
}
