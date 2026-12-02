// Shared by the Razorpay Edge Functions: talking to Razorpay, checking its signatures and
// applying a payment to the member.
//
// Secrets (supabase secrets set ...), none of which ever ship in the app or on stepq.in:
//   RAZORPAY_KEY_ID             rzp_test_… while testing, rzp_live_… once live
//   RAZORPAY_KEY_SECRET         the secret that goes with the key id
//   RAZORPAY_WEBHOOK_SECRET     the secret typed in when adding the webhook in Razorpay
//   RAZORPAY_PLAN_PRO_MONTHLY   plan_… for ₹99 every month
//   RAZORPAY_PLAN_PRO_YEARLY    plan_… for ₹899 every year
// SUPABASE_URL and SUPABASE_SERVICE_ROLE_KEY are provided by Supabase.

import { createClient, type SupabaseClient } from "npm:@supabase/supabase-js@2";

export const API = "https://api.razorpay.com/v1";

export type Product = "pro_monthly" | "pro_yearly" | "qrun_hosting" | "streak_restore";
export const PRODUCTS: readonly Product[] = ["pro_monthly", "pro_yearly", "qrun_hosting", "streak_restore"];

export function env(name: string): string {
  const v = Deno.env.get(name);
  if (!v) throw new Error(`Missing secret ${name}`);
  return v;
}

/** Live keys charge real money; test keys don't. Recorded on every payment. */
export function isLive(): boolean {
  return env("RAZORPAY_KEY_ID").startsWith("rzp_live_");
}

export function planIdFor(product: Product): string | null {
  if (product === "pro_monthly") return env("RAZORPAY_PLAN_PRO_MONTHLY");
  if (product === "pro_yearly") return env("RAZORPAY_PLAN_PRO_YEARLY");
  return null;
}

/** Calls the Razorpay API with the secret key. Throws with Razorpay's description on errors. */
export async function razorpay<T = Record<string, unknown>>(method: "GET" | "POST", path: string, body?: unknown): Promise<T> {
  const auth = btoa(`${env("RAZORPAY_KEY_ID")}:${env("RAZORPAY_KEY_SECRET")}`);
  const res = await fetch(`${API}${path}`, {
    method,
    headers: { Authorization: `Basic ${auth}`, "Content-Type": "application/json" },
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  const data = await res.json().catch(() => ({}));
  if (!res.ok) {
    const desc = (data as { error?: { description?: string } })?.error?.description ?? `HTTP ${res.status}`;
    throw new Error(`Razorpay ${method} ${path.split("?")[0]}: ${desc}`);
  }
  return data as T;
}

async function hmacHex(secret: string, message: string): Promise<string> {
  const key = await crypto.subtle.importKey(
    "raw",
    new TextEncoder().encode(secret),
    { name: "HMAC", hash: "SHA-256" },
    false,
    ["sign"],
  );
  const sig = new Uint8Array(await crypto.subtle.sign("HMAC", key, new TextEncoder().encode(message)));
  return Array.from(sig, (b) => b.toString(16).padStart(2, "0")).join("");
}

/** Compares in constant time, so a signature can't be guessed byte by byte. */
function sameText(a: string, b: string): boolean {
  if (a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i++) diff |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return diff === 0;
}

/**
 * Checks the signature checkout hands back: HMAC-SHA256 with the key secret over
 * "order_id|payment_id" for an order, or "payment_id|subscription_id" for a subscription.
 */
export async function checkoutSignatureOk(
  p: { orderId?: string; subscriptionId?: string; paymentId: string; signature: string },
): Promise<boolean> {
  const message = p.orderId ? `${p.orderId}|${p.paymentId}` : `${p.paymentId}|${p.subscriptionId}`;
  return sameText(await hmacHex(env("RAZORPAY_KEY_SECRET"), message), p.signature.toLowerCase());
}

/** Checks a webhook's X-Razorpay-Signature: HMAC-SHA256 of the raw body with the webhook secret. */
export async function webhookSignatureOk(rawBody: string, signature: string | null): Promise<boolean> {
  if (!signature) return false;
  return sameText(await hmacHex(env("RAZORPAY_WEBHOOK_SECRET"), rawBody), signature.toLowerCase());
}

export function serviceClient(): SupabaseClient {
  return createClient(env("SUPABASE_URL"), env("SUPABASE_SERVICE_ROLE_KEY"), {
    auth: { persistSession: false, autoRefreshToken: false },
  });
}

export function db() {
  return serviceClient().schema("app");
}

/** The signed-in StepQ member calling the function, from their access token, or null. */
export async function caller(req: Request): Promise<{ id: string; email?: string } | null> {
  const token = (req.headers.get("Authorization") ?? "").replace(/^Bearer\s+/i, "");
  if (!token) return null;
  const { data, error } = await serviceClient().auth.getUser(token);
  return error || !data.user ? null : { id: data.user.id, email: data.user.email ?? undefined };
}

export type RzpPayment = {
  id: string;
  amount: number;
  currency: string;
  status: "created" | "authorized" | "captured" | "refunded" | "failed";
  order_id?: string | null;
  invoice_id?: string | null;
  amount_refunded?: number;
  error_description?: string | null;
};

export type RzpSubscription = {
  id: string;
  plan_id: string;
  status: string;
  current_end?: number | null;
  notes?: Record<string, string> | unknown[];
};

export function unixToIso(t: number | null | undefined): string | null {
  return t ? new Date(t * 1000).toISOString() : null;
}

/**
 * Makes sure a payment Razorpay says is authorized is also captured, so the money is actually
 * taken (and not auto-refunded days later). Returns the payment as it is now.
 */
export async function ensureCaptured(p: RzpPayment): Promise<RzpPayment> {
  if (p.status !== "authorized") return p;
  return await razorpay<RzpPayment>("POST", `/payments/${p.id}/capture`, { amount: p.amount, currency: p.currency });
}

/**
 * Applies a captured one-time payment: credits the member once. Returns what they have now,
 * or null when the order isn't one of ours.
 */
export async function applyOrderPayment(orderId: string, p: RzpPayment) {
  const { data, error } = await db().rpc("razorpay_mark_paid", {
    p_order_id: orderId,
    p_payment_id: p.id,
    p_amount_paise: p.amount,
  });
  if (error) {
    if (error.code === "P0002") return null;
    throw new Error(error.message);
  }
  return data as { product: Product; credits: Record<string, number> };
}

/**
 * Applies the state of a Pro subscription (and, when given, one captured charge). Returns the
 * plan now in force; null when the member's account is gone; undefined when the subscription
 * isn't one of ours.
 */
export async function applySubscription(
  s: RzpSubscription,
  charge?: RzpPayment | null,
  cancelAtPeriodEnd?: boolean,
): Promise<string | null | undefined> {
  const paid = charge && charge.status === "captured" ? charge : null;
  const { data, error } = await db().rpc("razorpay_apply_subscription", {
    p_subscription_id: s.id,
    p_status: s.status,
    p_current_end: unixToIso(s.current_end),
    p_payment_id: paid?.id ?? null,
    p_amount_paise: paid?.amount ?? null,
    p_cancel_at_period_end: cancelAtPeriodEnd ?? null,
  });
  if (error) {
    if (error.code === "P0002") return undefined;
    throw new Error(error.message);
  }
  return data as string | null;
}

/** An error whose message is written for the member and is safe to show them. */
export class UserError extends Error {
  constructor(message: string, readonly status = 400) {
    super(message);
  }
}

export function json(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });
}
