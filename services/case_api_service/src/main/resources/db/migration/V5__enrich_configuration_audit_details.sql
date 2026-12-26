UPDATE configuration_audit audit
SET details = audit.details || jsonb_strip_nulls(jsonb_build_object(
    'version', scheme.version_number,
    'newPrefix', scheme.prefix,
    'effectiveFrom', scheme.effective_from,
    'reason', scheme.change_reason
))
FROM numbering_scheme scheme
WHERE audit.action = 'CREATED'
  AND (audit.details ->> 'numberingSchemeId')::BIGINT = scheme.id;

UPDATE configuration_audit audit
SET details = audit.details || jsonb_strip_nulls(jsonb_build_object(
    'version', scheme.version_number,
    'newPrefix', scheme.prefix,
    'effectiveFrom', scheme.effective_from,
    'reason', scheme.change_reason
))
FROM numbering_scheme scheme
WHERE audit.entity_type = 'NUMBERING_SCHEME'
  AND audit.entity_id = scheme.id;
