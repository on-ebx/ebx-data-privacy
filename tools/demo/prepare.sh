#!/bin/bash
# Recreates every demo data set of docs/DEMO.md (each script first removes its own set, then checks what it built).
#
#   EBX_AUTHORIZATION='Basic …' tools/demo/prepare.sh
#
# Run it before a demo, or after "Reset the demo" (menu Démonstration of the DataPrivacy perspective). Prints one line per
# set; the details are in /tmp/ebx-privacy-demo-<set>.log. Stops at the first set that fails.
set -u
here="$(cd "$(dirname "$0")/../test" && pwd)"
: "${EBX_AUTHORIZATION:?set EBX_AUTHORIZATION (Basic …) first}"
for set in b2c_onboarding international kyc breach external_systems; do
  log="/tmp/ebx-privacy-demo-$set.log"
  if python3 -I "$here/${set}_test.py" --keep > "$log" 2>&1; then
    echo "OK    $set ($(grep -c '^OK' "$log") checks)"
  else
    echo "FAIL  $set — see $log"; grep '^FAIL' "$log" | head -5; exit 1
  fi
done
# the English twins of the texts the sets wrote in French (activities, purposes, transfers, systems…)
python3 -I "$here/../seed/english.py" || { echo "FAIL  English texts — see above"; exit 1; }
echo "Demo data ready."
