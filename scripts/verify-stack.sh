#!/usr/bin/env bash
set -euo pipefail

BASE_URL="${BASE_URL:-http://localhost:8080}"

echo "Waiting for $BASE_URL/actuator/health..."
for i in $(seq 1 60); do
  if curl -sf "$BASE_URL/actuator/health" | grep -q '"UP"'; then
    echo "Service is UP."
    break
  fi
  if [ "$i" -eq 60 ]; then
    echo "ERROR: Service did not become healthy in time" >&2
    exit 1
  fi
  sleep 2
done

G1_PAYLOAD='{
  "termSheet": {
    "instrumentId": "EXCEL-PARITY-1",
    "type": "FIXED",
    "currency": "USD",
    "faceValue": "100",
    "issueDate": "2007-11-15",
    "maturityDate": "2017-11-15",
    "couponFrequency": "SEMI_ANNUAL",
    "couponRates": [{"effectiveFrom": "2007-11-15", "rate": "0.0575"}],
    "dayCount": "THIRTY_360_US",
    "businessDayConvention": "UNADJUSTED",
    "calendarId": "WEEKENDS",
    "endOfMonth": false,
    "stubRule": "NONE",
    "redemptionPercent": "100"
  },
  "settlementDate": "2008-02-15",
  "compoundingFrequency": 2,
  "pricing": {"mode": "YIELD", "yield": "0.065"},
  "options": {"tier": "EXACT", "oracle": "ALWAYS", "includeTrace": true}
}'

PRICE_RESP=$(curl -sf -X POST "$BASE_URL/v1/price" -H "Content-Type: application/json" -d "$G1_PAYLOAD")
echo "$PRICE_RESP" | grep -q '"cleanPrice":"94.6343616213"' || {
  echo "ERROR: G1 cleanPrice mismatch: $PRICE_RESP" >&2
  exit 1
}

INPUT_HASH=$(echo "$PRICE_RESP" | sed -n 's/.*"inputHash":"\([0-9a-f]\{64\}\)".*/\1/p')
if [ -z "$INPUT_HASH" ]; then
  echo "ERROR: Missing inputHash in price response" >&2
  exit 1
fi

REPLAY_RESP=$(curl -sf -X POST "$BASE_URL/v1/replay" -H "Content-Type: application/json" -d "{\"inputHash\":\"$INPUT_HASH\"}")
echo "$REPLAY_RESP" | grep -q '"outcome":"MATCH"' || {
  echo "ERROR: Replay did not MATCH: $REPLAY_RESP" >&2
  exit 1
}

echo "Waiting for SIM-FEED-1 market-data snapshot..."
for i in $(seq 1 30); do
  if curl -sf "$BASE_URL/v1/market-data/snapshots/latest?feedId=SIM-FEED-1" | grep -q '"INR-GSEC"'; then
    echo "Latest snapshot verified."
    exit 0
  fi
  sleep 2
done

echo "ERROR: Snapshot for SIM-FEED-1 not available" >&2
exit 1
