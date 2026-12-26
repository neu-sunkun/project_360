CREATE OR REPLACE FUNCTION cdb_daily.classify_risk(p_domain text,p_indicator_1 text,p_indicator_2 text)
RETURNS TABLE(codes text[],risk_types uuid[],hold_reason text)
LANGUAGE plpgsql STABLE SET search_path=pg_catalog AS $$
DECLARE
  code_pattern constant text := 'RA?[0-9]+|XCY|RCY|CY[0-9]*|B|[$@]';
  normalized_code text;
  choices uuid[];
BEGIN
  codes := ARRAY[]::text[];
  risk_types := ARRAY[]::uuid[];

  -- Scan both strings. Split at punctuation and preserve compact sequences
  -- such as R5R7. Check the whole word before splitting so BRAND does not
  -- produce B and R70 does not produce R7.
  FOR normalized_code IN
    WITH words AS (
      SELECT m[1] AS word
      FROM regexp_matches(upper(concat_ws(' ',p_indicator_1,p_indicator_2)),
                          '[A-Z0-9_]+|[$@]', 'g') AS words(m)
    )
    SELECT DISTINCT cdb_daily.risk_code(m[1])
    FROM words
    CROSS JOIN LATERAL regexp_matches(word,code_pattern,'g') AS matches(m)
    WHERE word ~ ('^('||code_pattern||')+$')
    ORDER BY 1
  LOOP
    SELECT coalesce(array_agg(c.risk_type_id) FILTER(WHERE c.active),array_agg(c.risk_type_id))
    INTO choices
    FROM cdb_daily.indicator_catalogue c
    WHERE c.domain_schema=p_domain AND c.code=normalized_code;

    IF choices IS NULL THEN CONTINUE; END IF;
    -- An actual catalogue conflict still needs review. Keep scanning so the
    -- caller can see the remaining verified codes in the input.
    IF cardinality(choices)>1 THEN
      hold_reason := 'AMBIGUOUS_RISK_CODE';
      CONTINUE;
    END IF;
    codes := array_append(codes,normalized_code);
    risk_types := array_append(risk_types,choices[1]);
  END LOOP;

  RETURN NEXT;
END $$;
