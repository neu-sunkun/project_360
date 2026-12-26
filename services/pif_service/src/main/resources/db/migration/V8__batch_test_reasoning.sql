-- The thinking and effort each batch run sent (TestExtractor's Reasoning); NULL leaves them to the model, as did
-- every run before these columns.
ALTER TABLE batch_test_run
    ADD COLUMN thinking VARCHAR(20),
    ADD COLUMN effort   VARCHAR(20);
