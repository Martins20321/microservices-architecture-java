#!/usr/bin/env bash
set -euo pipefail

report_dir="$1"
mkdir -p "$report_dir"
scripts="$PWD/.github/ci"

if [[ "$GITHUB_EVENT_NAME" == pull_request ]]; then
  base_ref="${PR_BASE_SHA:?Missing PR base SHA}"
  base_repo=origin
elif [[ "$GITHUB_REF_NAME" == main ]]; then
  base_ref="${PUSH_BEFORE:?Missing previous main SHA}"
  base_repo=origin
else
  base_ref=refs/heads/main
  base_repo=https://github.com/Martins20321/microservices-architecture-java.git
fi
git fetch --no-tags --depth=1 "$base_repo" "$base_ref"
base_sha="$(git rev-parse FETCH_HEAD)"
base_dir="$(mktemp -d "$RUNNER_TEMP/sca-base.XXXXXX")"
git archive "$base_sha" | tar -xf - -C "$base_dir"
printf 'base=%s\ncandidate=%s\n' "$base_sha" "$(git rev-parse HEAD)" > "$report_dir/revisions.txt"

modules=(discovery gateway auth-service pedidos-service pagamentos-service inventario-service notificacoes-service infra)
expected_poms="$(printf '%s/pom.xml\n' "${modules[@]}" | LC_ALL=C sort)"
base_poms="$(git ls-tree -r --name-only "$base_sha" | awk '/(^|\/)pom\.xml$/' | LC_ALL=C sort)"
candidate_poms="$(git ls-files | awk '/(^|\/)pom\.xml$/' | LC_ALL=C sort)"
if [[ "$base_poms" != "$expected_poms" || "$candidate_poms" != "$expected_poms" ]]; then
  echo 'Mudou o inventário de módulos Maven. Atualize a cobertura da CI antes de prosseguir.' >&2
  exit 1
fi

scanner="$RUNNER_TEMP/osv-scanner"
url='https://github.com/google/osv-scanner/releases/download/v2.7.1/osv-scanner_linux_amd64'
curl --fail --silent --show-error --location --retry 3 --output "$scanner" "$url"
printf '%s  %s\n' 'fb7dab19a8bd9bbe5c3189f09d4b7ee1820c9553a23bac202648a56efd2f6ee8' "$scanner" | sha256sum --check
chmod +x "$scanner"

scan_inputs=()
collect() {
  local source="$1" revision="$2" module target
  for module in "${modules[@]}"; do
    target="$report_dir/$revision/$module"
    mkdir -p "$target"
    local -a maven=(mvn --batch-mode --no-transfer-progress)
    if [[ "$module" != infra ]]; then
      maven=(sh ./mvnw --batch-mode --no-transfer-progress)
    fi
    local -a args=(
      org.apache.maven.plugins:maven-dependency-plugin:3.11.0:tree
      -DoutputType=json "-DoutputFile=$target/tree.json"
      org.cyclonedx:cyclonedx-maven-plugin:2.9.1:makeBom
      "-DoutputDirectory=$target" -DoutputFormat=json -DincludeTestScope=true -Dcyclonedx.skipAttach=true
    )
    (cd "$source/$module" && "${maven[@]}" "${args[@]}")
    python3 "$scripts/sca_policy.py" prepare "$target"
    scan_inputs+=(--lockfile "$target/resolved.cdx.json")
  done
}

collect "$base_dir" base
collect "$PWD" candidate

scanner_status=0
"$scanner" scan source --format json --all-packages --output-file "$report_dir/osv.json" "${scan_inputs[@]}" || scanner_status=$?
python3 "$scripts/sca_policy.py" "$report_dir" "$scanner_status" | tee -a "$GITHUB_STEP_SUMMARY"
