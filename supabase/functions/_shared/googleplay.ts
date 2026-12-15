// Shared by the Google Play Edge Functions (play-verify, play-notifications): asking Google's
// Play Developer API about a purchase and applying it to the member.
//
// Secrets (supabase secrets set ...), none of which ever ship in the app:
//   GOOGLE_PLAY_SERVICE_ACCOUNT  the JSON key of a Google Cloud service account that has
//                                "View financial data" and "Manage orders and subscriptions"
//                                for StepQ in Play Console → Users and permissions
//   PLAY_RTDN_SECRET             a long random string, also put at the end of the Pub/Sub push
//                                URL (…/play-notifications?secret=…)
// SUPABASE_URL and SUPABASE_SERVICE_ROLE_KEY are provided by Supabase.

import { createClient, type SupabaseClient } from "npm:@supabase/supabase-js@2";

export const PACKAGE = "in.stepq.app";
const API = `https://androidpublisher.googleapis.com/androidpublisher/v3/applications/${PACKAGE}`;

export const SUBSCRIPTIONS = new Set(["pro_monthly", "pro_yearly"]);
export const ONE_TIME = new Set(["qrun_hosting", "streak_restore"]);

export class UserError extends Error {}

export function env(name: string): string {
  const v = Deno.env.get(name);
  if (!v) throw new Error(`Missing secret ${name}`);
  return v;
}

export function json(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), { status, headers: { "Content-Type": "application/json" } });
}

export function serviceClient(): SupabaseClient {
  return createClient(env("SUPABASE_URL"), env("SUPABASE_SERVICE_ROLE_KEY"), {
    auth: { persistSession: false, autoRefreshToken: false },
  });
}

export function db() {
  return serviceClient().schema("app");
}

/** The signed-in StepQ member calling the function, or null. */
export async function caller(req: Request): Promise<string | null> {
  const token = (req.headers.get("Authorization") ?? "").replace(/^Bearer\s+/i, "");
  if (!token) return null;
  const { data, error } = await serviceClient().auth.getUser(token);
  return error || !data.user ? null : data.user.id;
}

// ---------------------------------------------------------------------------------------
// Google OAuth for the service account (a signed JWT swapped for an access token)
// ---------------------------------------------------------------------------------------
let cached: { token: string; until: number } | null = null;

function b64url(bytes: Uint8Array | string): string {
  const b = typeof bytes === "string" ? new TextEncoder().encode(bytes) : bytes;
  let s = "";
  for (const x of b) s += String.fromCharCode(x);
  return btoa(s).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

async function accessToken(): Promise<string> {
  if (cached && cached.until > Date.now() + 60_000) return cached.token;
  const sa = JSON.parse(env("GOOGLE_PLAY_SERVICE_ACCOUNT")) as { client_email: string; private_key: string };
  const pem = sa.private_key.replace(/-----[^-]+-----/g, "").replace(/\s+/g, "");
  const der = Uint8Array.from(atob(pem), (c) => c.charCodeAt(0));
  const key = await crypto.subtle.importKey("pkcs8", der, { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" }, false, ["sign"]);
  const now = Math.floor(Date.now() / 1000);
  const unsigned = `${b64url(JSON.stringify({ alg: "RS256", typ: "JWT" }))}.${b64url(JSON.stringify({
    iss: sa.client_email,
    scope: "https://www.googleapis.com/auth/androidpublisher",
    aud: "https://oauth2.googleapis.com/token",
    iat: now,
    exp: now + 3600,
  }))}`;
  const sig = new Uint8Array(await crypto.subtle.sign("RSASSA-PKCS1-v1_5", key, new TextEncoder().encode(unsigned)));
  const res = await fetch("https://oauth2.googleapis.com/token", {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({
      grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer",
      assertion: `${unsigned}.${b64url(sig)}`,
    }),
  });
  const data = await res.json().catch(() => ({}));
  if (!res.ok || !data.access_token) throw new Error(`Google token: ${data.error_description ?? data.error ?? res.status}`);
  cached = { token: data.access_token, until: Date.now() + (data.expires_in ?? 3600) * 1000 };
  return cached.token;
}

async function play<T>(method: "GET" | "POST", path: string, body?: unknown): Promise<T> {
  const res = await fetch(`${API}${path}`, {
    method,
    headers: { Authorization: `Bearer ${await accessToken()}`, "Content-Type": "application/json" },
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  const text = await res.text();
  const data = text ? JSON.parse(text) : {};
  if (!res.ok) {
    const msg = data?.error?.message ?? `HTTP ${res.status}`;
    if (res.status === 404 || res.status === 410) throw new UserError("Google Play doesn't know this purchase.");
    throw new Error(`Play ${method} ${path.split("/tokens/")[0]}: ${msg}`);
  }
  return data as T;
}

// ---------------------------------------------------------------------------------------
// Subscriptions (purchases.subscriptionsv2)
// ---------------------------------------------------------------------------------------
export type PlaySubscription = {
  subscriptionState: string;
  latestOrderId?: string;
  acknowledgementState?: string;
  testPurchase?: Record<string, unknown>;
  externalAccountIdentifiers?: { obfuscatedExternalAccountId?: string };
  lineItems?: Array<{
    productId: string;
    expiryTime?: string;
    autoRenewingPlan?: { autoRenewEnabled?: boolean };
  }>;
};

export function getSubscription(token: string) {
  return play<PlaySubscription>("GET", `/purchases/subscriptionsv2/tokens/${encodeURIComponent(token)}`);
}

/**
 * Records what Google says about a subscription and acknowledges it (Google refunds a purchase
 * that isn't acknowledged within three days). [userId] is the caller (play-verify) or null (a
 * notification for a token we may already know). Returns the plan now in force, or null.
 */
export async function applySubscription(userId: string | null, token: string, revoked = false): Promise<string | null> {
  const sub = await getSubscription(token);
  const item = (sub.lineItems ?? []).find((l) => SUBSCRIPTIONS.has(l.productId));
  if (!item) throw new UserError("That isn't a StepQ Pro subscription.");
  // The app sets the member's id as the obfuscated account id when buying.
  const owner = sub.externalAccountIdentifiers?.obfuscatedExternalAccountId ?? null;
  if (userId && owner && owner !== userId) throw new UserError("This Google Play subscription belongs to another StepQ account.");

  const { data, error } = await db().rpc("play_apply_subscription", {
    p_user: userId ?? owner,
    p_token: token,
    p_product: item.productId,
    p_order_id: sub.latestOrderId ?? null,
    p_state: sub.subscriptionState,
    p_expires_at: item.expiryTime ?? null,
    p_auto_renew: item.autoRenewingPlan?.autoRenewEnabled ?? null,
    p_test: !!sub.testPurchase,
    p_revoked: revoked,
  });
  if (error) {
    if (error.code === "42501" || error.code === "P0002") throw new UserError(error.message);
    throw new Error(`play_apply_subscription: ${error.message}`);
  }

  if (sub.acknowledgementState === "ACKNOWLEDGEMENT_STATE_PENDING" &&
      ["SUBSCRIPTION_STATE_ACTIVE", "SUBSCRIPTION_STATE_IN_GRACE_PERIOD"].includes(sub.subscriptionState)) {
    await play("POST", `/purchases/subscriptions/${item.productId}/tokens/${encodeURIComponent(token)}:acknowledge`, {})
      .catch((e) => console.error("acknowledge", e));
  }
  return data as string | null;
}

// ---------------------------------------------------------------------------------------
// One-time products (purchases.products)
// ---------------------------------------------------------------------------------------
export type PlayProductPurchase = {
  purchaseState: number; // 0 purchased, 1 cancelled, 2 pending
  consumptionState: number; // 0 not yet consumed, 1 consumed
  orderId?: string;
  quantity?: number;
  purchaseType?: number; // 0 = license tester
  obfuscatedExternalAccountId?: string;
};

/**
 * Grants a one-time purchase once (credits), then consumes it so the member can buy another.
 * Returns the member's credits.
 */
export async function grantProduct(userId: string, product: string, token: string): Promise<Record<string, number>> {
  if (!ONE_TIME.has(product)) throw new UserError("That isn't something StepQ sells.");
  const p = await play<PlayProductPurchase>("GET", `/purchases/products/${product}/tokens/${encodeURIComponent(token)}`);
  if (p.purchaseState === 2) throw new UserError("Google Play is still waiting for this payment. It's added as soon as it goes through.");
  if (p.purchaseState !== 0) throw new UserError("This purchase was cancelled.");
  if (p.obfuscatedExternalAccountId && p.obfuscatedExternalAccountId !== userId) {
    throw new UserError("This purchase belongs to another StepQ account.");
  }
  const { data, error } = await db().rpc("play_grant_purchase", {
    p_user: userId,
    p_token: token,
    p_product: product,
    p_order_id: p.orderId ?? null,
    p_quantity: p.quantity ?? 1,
    p_test: p.purchaseType === 0,
  });
  if (error) {
    if (error.code === "42501" || error.code === "P0002") throw new UserError(error.message);
    throw new Error(`play_grant_purchase: ${error.message}`);
  }
  // Granted (or already granted before): consume it, which also acknowledges it.
  if (p.consumptionState === 0) {
    await play("POST", `/purchases/products/${product}/tokens/${encodeURIComponent(token)}:consume`)
      .catch((e) => console.error("consume", e));
  }
  return data as Record<string, number>;
}
