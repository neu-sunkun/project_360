-- The Workbench user who uploaded an email through the temporary test intake (/api/pif-test/intake/emails); null for
-- mailbox mail. With pif.test.uploader-acts-as-tr (EKS dev only) that tester may act as the TR of the order it made.
-- The first uploader of an email keeps it: a repeat upload of the same bytes is the same row.
ALTER TABLE inbound_email ADD COLUMN uploaded_by VARCHAR(200);
