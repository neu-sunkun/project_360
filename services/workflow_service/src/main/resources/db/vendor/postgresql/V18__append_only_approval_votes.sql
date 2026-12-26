CREATE FUNCTION application.reject_approval_vote_mutation() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN RAISE EXCEPTION 'Approval votes are append-only'; END;
$$;
CREATE TRIGGER approval_vote_append_only BEFORE UPDATE OR DELETE ON application.approval_vote
FOR EACH ROW EXECUTE FUNCTION application.reject_approval_vote_mutation();
CREATE TRIGGER approval_vote_no_truncate BEFORE TRUNCATE ON application.approval_vote
FOR EACH STATEMENT EXECUTE FUNCTION application.reject_approval_vote_mutation();
