#!/usr/bin/env bash
set -euo pipefail

report_dir="$1"
mkdir -p "$report_dir"
scanner="$RUNNER_TEMP/osv-scanner"
url='https://github.com/google/osv-scanner/releases/download/v2.7.1/osv-scanner_linux_amd64'
curl --fail --silent --show-error --location --retry 3 --output "$scanner" "$url"
printf '%s  %s\n' 'fb7dab19a8bd9bbe5c3189f09d4b7ee1820c9553a23bac202648a56efd2f6ee8' "$scanner" | sha256sum --check
chmod +x "$scanner"

scan_inputs=()
for module in discovery gateway auth-service pedidos-service pagamentos-service inventario-service notificacoes-service infra; do
  maven=(mvn --batch-mode --no-transfer-progress)
  if [[ "$module" != infra ]]; then
    maven=(sh ./mvnw --batch-mode --no-transfer-progress)
  fi
  mkdir -p "$report_dir/$module"
  (
    cd "$module"
    args=(
      org.cyclonedx:cyclonedx-maven-plugin:2.9.1:makeBom
      "-DoutputDirectory=$report_dir/$module"
      -DoutputFormat=json
      -DincludeTestScope=true
      -Dcyclonedx.skipAttach=true
    )
    "${maven[@]}" "${args[@]}"
  )
  bom="$report_dir/$module/bom.json"
  python3 -c 'import json, sys
with open(sys.argv[1], encoding="utf-8") as source:
    components = json.load(source).get("components", [])
    if not components or any(not component.get("purl") for component in components):
        sys.exit(f"Missing Maven package identifiers in {sys.argv[1]}")
' "$bom"
  scan_inputs+=(--lockfile "$bom")
done

# Propagate the scanner's exit code for both findings and operational errors.
exec "$scanner" scan source --format json --all-packages --output-file "$report_dir/osv.json" "${scan_inputs[@]}"
