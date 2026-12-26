#!/usr/bin/env bash
# Source from the deploy step. The caller defines die, NAMESPACE and the namespace-scoped
# kubectl command array. Set release to the descriptor's release before checking Secrets.

verify_required_secrets() {
  local desc=$1 definition name key payload
  while IFS= read -r definition; do
    name="$(jq -er '.name' <<<"$definition")"
    payload="$("${kubectl[@]}" get secret "$name" -o json --request-timeout=10s 2>/dev/null)" ||
      die "$release cannot read required Secret $name in $NAMESPACE; provision it or check runner get permission"
    while IFS= read -r key; do
      jq -e --arg key "$key" '(.data[$key] // "") | type == "string" and length > 0' <<<"$payload" >/dev/null ||
        die "$release: Secret $name needs nonempty key $key before deployment; complete the owning database/private-channel configuration"
    done < <(jq -r '.requiredKeys // [] | .[]' <<<"$definition")
  done < <(jq -c '.secrets // [] | .[]' "$desc")
}

verify_feature_trust() {
  local name document
  name="$(jq -r '.featureTrust.configMapName // empty' "$1")"
  [[ -n $name ]] || return 0
  document="$("${kubectl[@]}" get configmap "$name" -o json)" || die "missing public feature trust ConfigMap $name in $NAMESPACE"
  jq -e '.data["trust.json"] | fromjson |
    # Every feature service, pif-service included.
    (keys == ["client360","export","gateway","inhousesystems","mastersearch","pif-service"]) and
    all(.[]; .kty == "EC" and .crv == "P-256" and (.x|type) == "string" and (.y|type) == "string" and (has("d")|not))' <<<"$document" >/dev/null \
    || die "invalid public feature trust registry in $name"
}
