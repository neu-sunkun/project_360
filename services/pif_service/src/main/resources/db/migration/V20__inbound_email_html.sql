-- Keep the original HTML alternative for the review viewer after the verified S3 archive may clear raw_mime.
-- Existing inbound rows have no recoverable display HTML and remain NULL.
ALTER TABLE inbound_email ADD COLUMN html_body TEXT;
