CREATE SEQUENCE case_application.business_calendar_code_seq START WITH 1;

SELECT setval(
    'case_application.business_calendar_code_seq',
    COALESCE((
        SELECT MAX(SUBSTRING(code FROM '^CAL-([0-9]+)$')::BIGINT)
        FROM case_application.business_calendar
        WHERE code ~ '^CAL-[0-9]+$'
    ), 0) + 1,
    FALSE
);

ALTER TABLE case_application.business_calendar
    ALTER COLUMN code SET DEFAULT (
        'CAL-' || LPAD(
            nextval('case_application.business_calendar_code_seq'::regclass)::TEXT,
            6,
            '0'
        )
    );
