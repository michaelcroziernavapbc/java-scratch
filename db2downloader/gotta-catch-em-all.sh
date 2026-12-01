#!/bin/bash

set -xeo pipefail

TODAY="$(date +%Y-%m-%d)"
MY_SECRET="$(cat .password)"

cd "$(dirname $0)"
# Connection details still live in the job JSON; only the password goes through the environment.
JOB=six-months.json
#JOB=two-months-makeup.json
gradle installDist
set +x
export DB2_PASSWORD="$(jq -r .password "$JOB")"
set -x
time ./download \
  --db2-uri "$(jq -r .url "$JOB")" \
  --db2-username "$(jq -r .username "$JOB")" \
  --db2-password-env DB2_PASSWORD \
  --months-back "$(jq -r .monthsBack "$JOB")" \
  --snapshot-date "$TODAY" \
  --s3-bucket-prefix "${S3_BUCKET_PREFIX:?set S3_BUCKET_PREFIX}" \
  --batch-size "$(jq -r .batchSize "$JOB")" \
  --segments "$(jq -r '.segments | join(",")' "$JOB")"

cd output
zip --password "${MY_SECRET}" -r "zips/${TODAY}.zip" "${TODAY}"

open "https://sonj.sharepoint.com/:f:/s/DOLUIModernization363/IgBsc5KsSa7TSZfuBMg25_DBARFbwwv0jLITZiWvTc1jrbY?e=R3rc2k"
