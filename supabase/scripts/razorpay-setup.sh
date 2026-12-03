#!/usr/bin/env bash
# Turns on Razorpay payments for a Supabase project in one go (steps 2, 4 and part of 5 in
# supabase/README.md): creates the two Pro plans in Razorpay if they aren't there yet, stores
# the keys as Supabase secrets, and deploys the two payment functions.
#
# Run it from the repo root with the Supabase CLI logged in and linked to the project:
#   RAZORPAY_KEY_ID=rzp_test_xxx supabase/scripts/razorpay-setup.sh
# It asks for the key secret, so the secret never lands in a file or your shell history.
# Needs curl, jq and openssl. Safe to run again: it reuses plans that already exist.
set -euo pipefail

: "${RAZORPAY_KEY_ID:?Set RAZORPAY_KEY_ID to your rzp_test_… (or rzp_live_…) key id}"
case "$RAZORPAY_KEY_ID" in rzp_test_* | rzp_live_*) ;; *) echo "RAZORPAY_KEY_ID should start with rzp_test_ or rzp_live_" >&2; exit 1 ;; esac
for tool in curl jq openssl supabase; do command -v "$tool" > /dev/null || { echo "Install $tool first." >&2; exit 1; }; done

if [ -z "${RAZORPAY_KEY_SECRET:-}" ]; then
  read -rsp "Razorpay key secret for $RAZORPAY_KEY_ID: " RAZORPAY_KEY_SECRET
  echo
fi

api() {
  curl -sS --fail-with-body -u "$RAZORPAY_KEY_ID:$RAZORPAY_KEY_SECRET" -H "Content-Type: application/json" "$@"
}

echo "Checking the key with Razorpay…"
plans=$(api "https://api.razorpay.com/v1/plans?count=100") || { echo "Razorpay refused the key: $plans" >&2; exit 1; }

# plan <name> <period> <amount in paise> <description>: the plan's id, made if missing.
plan() {
  local id
  id=$(jq -r --arg n "$1" --argjson a "$3" '[.items[] | select(.item.name == $n and .item.amount == $a)][0].id // empty' <<< "$plans")
  if [ -z "$id" ]; then
    id=$(api -X POST https://api.razorpay.com/v1/plans -d "$(jq -n --arg n "$1" --arg p "$2" --argjson a "$3" --arg d "$4" \
      '{period: $p, interval: 1, item: {name: $n, amount: $a, currency: "INR", description: $d}}')" | jq -r .id)
    echo "Made the plan \"$1\": $id" >&2
  else
    echo "Using the plan \"$1\": $id" >&2
  fi
  echo "$id"
}

monthly=$(plan "StepQ Pro monthly" monthly 9900 "StepQ Pro, billed every month")
yearly=$(plan "StepQ Pro yearly" yearly 89900 "StepQ Pro, billed every year")
webhook_secret=$(openssl rand -hex 32)

echo "Saving the Supabase secrets…"
supabase secrets set \
  RAZORPAY_KEY_ID="$RAZORPAY_KEY_ID" \
  RAZORPAY_KEY_SECRET="$RAZORPAY_KEY_SECRET" \
  RAZORPAY_WEBHOOK_SECRET="$webhook_secret" \
  RAZORPAY_PLAN_PRO_MONTHLY="$monthly" \
  RAZORPAY_PLAN_PRO_YEARLY="$yearly"

echo "Deploying the payment functions…"
supabase functions deploy razorpay-checkout
supabase functions deploy razorpay-webhook --no-verify-jwt

ref=$(supabase projects list -o json 2> /dev/null | jq -r '.[] | select(.linked) | .id' | head -1)
cat << DONE

Done. Last step, in the Razorpay dashboard (same mode as the key) →
Account & Settings → Webhooks → Add new webhook:
  URL:    https://${ref:-<project-ref>}.supabase.co/functions/v1/razorpay-webhook
  Secret: $webhook_secret
  Events: the ones listed in supabase/README.md ("Turning it on", step 5).
Every run makes a new webhook secret, so update the webhook if you run this again.
DONE
