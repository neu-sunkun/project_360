--
-- PostgreSQL database dump
--

\restrict yUwmamXozfj69YjbPf0MBy4GnbPut95aIdRwrGM9dMjpbedccDXj0LSNewbDjMe

-- Dumped from database version 15.19 (Debian 15.19-1.pgdg13+2)
-- Dumped by pg_dump version 15.19 (Debian 15.19-1.pgdg13+2)

SET statement_timeout = 0;
SET lock_timeout = 0;
SET idle_in_transaction_session_timeout = 0;
SET client_encoding = 'UTF8';
SET standard_conforming_strings = on;
SELECT pg_catalog.set_config('search_path', '', false);
SET check_function_bodies = false;
SET xmloption = content;
SET client_min_messages = warning;
SET row_security = off;

--
-- Name: rbac; Type: SCHEMA; Schema: -; Owner: -
--

CREATE SCHEMA rbac;


--
-- Name: SCHEMA rbac; Type: COMMENT; Schema: -; Owner: -
--

COMMENT ON SCHEMA rbac IS 'Schema version 2: seven-table Entra/local role-based access; live role resolution, full daily refresh.';


--
-- Name: audit_change(); Type: FUNCTION; Schema: rbac; Owner: -
--

CREATE FUNCTION rbac.audit_change() RETURNS trigger
    LANGUAGE plpgsql
    SET search_path TO 'pg_catalog', 'rbac'
    AS $$
DECLARE
  old_doc jsonb;
  new_doc jsonb;
  entity jsonb;
  -- Avoid copying profile attributes or refresh timestamps into policy history.
  ignored text[] := ARRAY['display_name','user_principal_name','mail','last_synced_at','updated_at'];
BEGIN
  IF TG_OP <> 'INSERT' THEN old_doc := to_jsonb(OLD) - ignored; END IF;
  IF TG_OP <> 'DELETE' THEN new_doc := to_jsonb(NEW) - ignored; END IF;
  IF TG_OP = 'UPDATE' AND old_doc IS NOT DISTINCT FROM new_doc THEN RETURN NEW; END IF;
  entity := COALESCE(new_doc, old_doc);
  INSERT INTO rbac.access_audit_events
    (tenant_id, actor_object_id, actor_kind, request_id, change_reason,
     table_name, operation, before_data, after_data)
  VALUES
    ((entity->>'tenant_id')::uuid,
     NULLIF(current_setting('rbac.actor_object_id', true), '')::uuid,
     COALESCE(NULLIF(current_setting('rbac.actor_kind', true), ''), 'DATABASE'),
     NULLIF(current_setting('rbac.request_id', true), ''),
     NULLIF(current_setting('rbac.change_reason', true), ''),
     TG_TABLE_NAME, TG_OP, old_doc, new_doc);
  IF TG_OP = 'DELETE' THEN RETURN OLD; ELSE RETURN NEW; END IF;
END $$;


--
-- Name: protect_directory_identity(); Type: FUNCTION; Schema: rbac; Owner: -
--

CREATE FUNCTION rbac.protect_directory_identity() RETURNS trigger
    LANGUAGE plpgsql
    SET search_path TO 'pg_catalog', 'rbac'
    AS $$
BEGIN
  IF NEW.tenant_id IS DISTINCT FROM OLD.tenant_id OR NEW.id IS DISTINCT FROM OLD.id
     OR NEW.entra_object_id IS DISTINCT FROM OLD.entra_object_id THEN
    RAISE EXCEPTION 'Directory identity is immutable' USING ERRCODE = '23514';
  END IF;
  IF TG_TABLE_NAME = 'groups' AND to_jsonb(NEW)->>'source' IS DISTINCT FROM to_jsonb(OLD)->>'source' THEN
    RAISE EXCEPTION 'Group source is immutable' USING ERRCODE = '23514';
  END IF;
  RETURN NEW;
END $$;


--
-- Name: reject_audit_mutation(); Type: FUNCTION; Schema: rbac; Owner: -
--

CREATE FUNCTION rbac.reject_audit_mutation() RETURNS trigger
    LANGUAGE plpgsql
    SET search_path TO 'pg_catalog', 'rbac'
    AS $$
BEGIN RAISE EXCEPTION 'Access audit history is append-only' USING ERRCODE = '23514'; END $$;


--
-- Name: resolve_user_access(uuid, uuid); Type: FUNCTION; Schema: rbac; Owner: -
--

CREATE FUNCTION rbac.resolve_user_access(p_tenant_id uuid, p_entra_object_id uuid) RETURNS TABLE(access_enabled boolean, role_ids uuid[], role_codes text[])
    LANGUAGE sql STABLE
    SET search_path TO 'pg_catalog', 'rbac'
    AS $$
  WITH eligible_user AS (
    SELECT u.tenant_id, u.id
    FROM rbac.users u JOIN rbac.sync_state s ON s.tenant_id=u.tenant_id
    WHERE u.tenant_id=p_tenant_id AND u.entra_object_id=p_entra_object_id
      AND s.is_active AND u.account_enabled IS TRUE AND NOT u.is_suspended
      AND u.directory_deleted_at IS NULL
      AND s.last_successful_sync_at <= statement_timestamp()
      AND s.last_successful_sync_at >= statement_timestamp()-s.max_directory_age
  ), group_grants AS (
    SELECT a.role_id
    FROM eligible_user u
    JOIN rbac.memberships m ON m.tenant_id=u.tenant_id AND m.user_id=u.id
    JOIN rbac.groups g ON g.tenant_id=m.tenant_id AND g.id=m.group_id
    JOIN rbac.role_assignments a ON a.tenant_id=g.tenant_id AND a.group_id=g.id
    WHERE g.is_active AND g.directory_deleted_at IS NULL AND a.effect='GRANT'
      AND a.valid_from <= statement_timestamp()
      AND (a.expires_at IS NULL OR a.expires_at > statement_timestamp())
  ), user_overrides AS (
    SELECT a.role_id, a.effect FROM eligible_user u
    JOIN rbac.role_assignments a ON a.tenant_id=u.tenant_id AND a.user_id=u.id
    WHERE a.valid_from <= statement_timestamp()
      AND (a.expires_at IS NULL OR a.expires_at > statement_timestamp())
  ), granted_roles AS (
    SELECT role_id FROM group_grants
    UNION SELECT role_id FROM user_overrides WHERE effect='GRANT'
  ), final_roles AS (
    SELECT r.id,r.code FROM granted_roles g
    JOIN rbac.roles r ON r.tenant_id=p_tenant_id AND r.id=g.role_id AND r.is_active
    WHERE NOT EXISTS (SELECT 1 FROM user_overrides d WHERE d.role_id=r.id AND d.effect='DENY')
  )
  SELECT EXISTS (SELECT 1 FROM eligible_user),
    ARRAY(SELECT id FROM final_roles ORDER BY code),
    ARRAY(SELECT code FROM final_roles ORDER BY code);
$$;


--
-- Name: FUNCTION resolve_user_access(p_tenant_id uuid, p_entra_object_id uuid); Type: COMMENT; Schema: rbac; Owner: -
--

COMMENT ON FUNCTION rbac.resolve_user_access(p_tenant_id uuid, p_entra_object_id uuid) IS 'On-demand roles only. Group grants plus individual grants minus individual denials. Unknown/disabled/suspended/stale identities fail closed.';


--
-- Name: touch_updated_at(); Type: FUNCTION; Schema: rbac; Owner: -
--

CREATE FUNCTION rbac.touch_updated_at() RETURNS trigger
    LANGUAGE plpgsql
    SET search_path TO 'pg_catalog', 'rbac'
    AS $$
BEGIN NEW.updated_at := statement_timestamp(); RETURN NEW; END $$;


SET default_tablespace = '';

SET default_table_access_method = heap;

--
-- Name: access_audit_events; Type: TABLE; Schema: rbac; Owner: -
--

CREATE TABLE rbac.access_audit_events (
    id bigint NOT NULL,
    tenant_id uuid NOT NULL,
    occurred_at timestamp with time zone DEFAULT clock_timestamp() NOT NULL,
    actor_object_id uuid,
    actor_kind text NOT NULL,
    request_id text,
    change_reason text,
    table_name text NOT NULL,
    operation text NOT NULL,
    before_data jsonb,
    after_data jsonb,
    CONSTRAINT access_audit_events_operation_check CHECK ((operation = ANY (ARRAY['INSERT'::text, 'UPDATE'::text, 'DELETE'::text])))
);


--
-- Name: COLUMN access_audit_events.occurred_at; Type: COMMENT; Schema: rbac; Owner: -
--

COMMENT ON COLUMN rbac.access_audit_events.occurred_at IS 'Timezone-aware instant. Database display and offset-free input use Asia/Singapore (UTC+08:00); preserve explicit offsets.';


--
-- Name: access_audit_events_id_seq; Type: SEQUENCE; Schema: rbac; Owner: -
--

ALTER TABLE rbac.access_audit_events ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME rbac.access_audit_events_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);


--
-- Name: groups; Type: TABLE; Schema: rbac; Owner: -
--

CREATE TABLE rbac.groups (
    tenant_id uuid NOT NULL,
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    source text NOT NULL,
    entra_object_id uuid,
    display_name text NOT NULL,
    description text,
    security_enabled boolean,
    mail_enabled boolean,
    group_types text[] DEFAULT '{}'::text[] NOT NULL,
    is_active boolean DEFAULT true NOT NULL,
    directory_deleted_at timestamp with time zone,
    last_synced_at timestamp with time zone,
    created_at timestamp with time zone DEFAULT transaction_timestamp() NOT NULL,
    updated_at timestamp with time zone DEFAULT transaction_timestamp() NOT NULL,
    CONSTRAINT groups_check CHECK ((((source = 'ENTRA'::text) AND (entra_object_id IS NOT NULL)) OR ((source = 'LOCAL'::text) AND (entra_object_id IS NULL)))),
    CONSTRAINT groups_check1 CHECK (((source = 'ENTRA'::text) OR ((directory_deleted_at IS NULL) AND (last_synced_at IS NULL)))),
    CONSTRAINT groups_display_name_check CHECK ((btrim(display_name) <> ''::text)),
    CONSTRAINT groups_source_check CHECK ((source = ANY (ARRAY['ENTRA'::text, 'LOCAL'::text])))
);


--
-- Name: COLUMN groups.directory_deleted_at; Type: COMMENT; Schema: rbac; Owner: -
--

COMMENT ON COLUMN rbac.groups.directory_deleted_at IS 'Timezone-aware instant. Database display and offset-free input use Asia/Singapore (UTC+08:00); preserve explicit offsets.';


--
-- Name: COLUMN groups.last_synced_at; Type: COMMENT; Schema: rbac; Owner: -
--

COMMENT ON COLUMN rbac.groups.last_synced_at IS 'Timezone-aware instant. Database display and offset-free input use Asia/Singapore (UTC+08:00); preserve explicit offsets.';


--
-- Name: COLUMN groups.created_at; Type: COMMENT; Schema: rbac; Owner: -
--

COMMENT ON COLUMN rbac.groups.created_at IS 'Timezone-aware instant. Database display and offset-free input use Asia/Singapore (UTC+08:00); preserve explicit offsets.';


--
-- Name: COLUMN groups.updated_at; Type: COMMENT; Schema: rbac; Owner: -
--

COMMENT ON COLUMN rbac.groups.updated_at IS 'Timezone-aware instant. Database display and offset-free input use Asia/Singapore (UTC+08:00); preserve explicit offsets.';


--
-- Name: memberships; Type: TABLE; Schema: rbac; Owner: -
--

CREATE TABLE rbac.memberships (
    tenant_id uuid NOT NULL,
    group_id uuid NOT NULL,
    user_id uuid NOT NULL,
    source text NOT NULL,
    last_synced_at timestamp with time zone,
    created_at timestamp with time zone DEFAULT transaction_timestamp() NOT NULL,
    updated_at timestamp with time zone DEFAULT transaction_timestamp() NOT NULL,
    CONSTRAINT memberships_check CHECK (((source = 'ENTRA'::text) OR (last_synced_at IS NULL))),
    CONSTRAINT memberships_source_check CHECK ((source = ANY (ARRAY['ENTRA'::text, 'LOCAL'::text])))
);


--
-- Name: TABLE memberships; Type: COMMENT; Schema: rbac; Owner: -
--

COMMENT ON TABLE rbac.memberships IS 'Direct user-group memberships; source matches immutable group source. No nested group inheritance in this version.';


--
-- Name: COLUMN memberships.last_synced_at; Type: COMMENT; Schema: rbac; Owner: -
--

COMMENT ON COLUMN rbac.memberships.last_synced_at IS 'Timezone-aware instant. Database display and offset-free input use Asia/Singapore (UTC+08:00); preserve explicit offsets.';


--
-- Name: COLUMN memberships.created_at; Type: COMMENT; Schema: rbac; Owner: -
--

COMMENT ON COLUMN rbac.memberships.created_at IS 'Timezone-aware instant. Database display and offset-free input use Asia/Singapore (UTC+08:00); preserve explicit offsets.';


--
-- Name: COLUMN memberships.updated_at; Type: COMMENT; Schema: rbac; Owner: -
--

COMMENT ON COLUMN rbac.memberships.updated_at IS 'Timezone-aware instant. Database display and offset-free input use Asia/Singapore (UTC+08:00); preserve explicit offsets.';


--
-- Name: role_assignments; Type: TABLE; Schema: rbac; Owner: -
--

CREATE TABLE rbac.role_assignments (
    tenant_id uuid NOT NULL,
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    role_id uuid NOT NULL,
    group_id uuid,
    user_id uuid,
    effect text NOT NULL,
    reason text NOT NULL,
    created_by_object_id uuid NOT NULL,
    updated_by_object_id uuid NOT NULL,
    valid_from timestamp with time zone DEFAULT transaction_timestamp() NOT NULL,
    expires_at timestamp with time zone,
    created_at timestamp with time zone DEFAULT transaction_timestamp() NOT NULL,
    updated_at timestamp with time zone DEFAULT transaction_timestamp() NOT NULL,
    CONSTRAINT role_assignments_check CHECK ((num_nonnulls(group_id, user_id) = 1)),
    CONSTRAINT role_assignments_check1 CHECK (((group_id IS NULL) OR (effect = 'GRANT'::text))),
    CONSTRAINT role_assignments_check2 CHECK (((expires_at IS NULL) OR (expires_at > valid_from))),
    CONSTRAINT role_assignments_effect_check CHECK ((effect = ANY (ARRAY['GRANT'::text, 'DENY'::text]))),
    CONSTRAINT role_assignments_reason_check CHECK ((btrim(reason) <> ''::text))
);


--
-- Name: TABLE role_assignments; Type: COMMENT; Schema: rbac; Owner: -
--

COMMENT ON TABLE rbac.role_assignments IS 'Local policy for either a group or a user; individual DENY wins over all grants.';


--
-- Name: COLUMN role_assignments.valid_from; Type: COMMENT; Schema: rbac; Owner: -
--

COMMENT ON COLUMN rbac.role_assignments.valid_from IS 'Timezone-aware instant. Database display and offset-free input use Asia/Singapore (UTC+08:00); preserve explicit offsets.';


--
-- Name: COLUMN role_assignments.expires_at; Type: COMMENT; Schema: rbac; Owner: -
--

COMMENT ON COLUMN rbac.role_assignments.expires_at IS 'Timezone-aware instant. Database display and offset-free input use Asia/Singapore (UTC+08:00); preserve explicit offsets.';


--
-- Name: COLUMN role_assignments.created_at; Type: COMMENT; Schema: rbac; Owner: -
--

COMMENT ON COLUMN rbac.role_assignments.created_at IS 'Timezone-aware instant. Database display and offset-free input use Asia/Singapore (UTC+08:00); preserve explicit offsets.';


--
-- Name: COLUMN role_assignments.updated_at; Type: COMMENT; Schema: rbac; Owner: -
--

COMMENT ON COLUMN rbac.role_assignments.updated_at IS 'Timezone-aware instant. Database display and offset-free input use Asia/Singapore (UTC+08:00); preserve explicit offsets.';


--
-- Name: roles; Type: TABLE; Schema: rbac; Owner: -
--

CREATE TABLE rbac.roles (
    tenant_id uuid NOT NULL,
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    code text NOT NULL,
    display_name text NOT NULL,
    description text,
    is_active boolean DEFAULT true NOT NULL,
    workflow_task_role boolean DEFAULT false NOT NULL,
    created_at timestamp with time zone DEFAULT transaction_timestamp() NOT NULL,
    updated_at timestamp with time zone DEFAULT transaction_timestamp() NOT NULL,
    CONSTRAINT roles_code_check CHECK ((code ~ '^[a-z][a-z0-9_.:-]{0,99}$'::text)),
    CONSTRAINT roles_display_name_check CHECK ((btrim(display_name) <> ''::text)),
    CONSTRAINT roles_workflow_task_role_check CHECK (NOT (workflow_task_role AND code IN ('admin','superadmin')))
);


--
-- Name: COLUMN roles.created_at; Type: COMMENT; Schema: rbac; Owner: -
--

COMMENT ON COLUMN rbac.roles.created_at IS 'Timezone-aware instant. Database display and offset-free input use Asia/Singapore (UTC+08:00); preserve explicit offsets.';


--
-- Name: COLUMN roles.updated_at; Type: COMMENT; Schema: rbac; Owner: -
--

COMMENT ON COLUMN rbac.roles.updated_at IS 'Timezone-aware instant. Database display and offset-free input use Asia/Singapore (UTC+08:00); preserve explicit offsets.';


--
-- Name: sync_state; Type: TABLE; Schema: rbac; Owner: -
--

CREATE TABLE rbac.sync_state (
    tenant_id uuid NOT NULL,
    policy_version bigint DEFAULT 0 NOT NULL,
    directory_version bigint DEFAULT 0 NOT NULL,
    last_successful_sync_at timestamp with time zone,
    max_directory_age interval DEFAULT '30:00:00'::interval NOT NULL,
    updated_at timestamp with time zone DEFAULT transaction_timestamp() NOT NULL,
    display_name text,
    is_active boolean DEFAULT true NOT NULL,
    last_run_status text DEFAULT 'NEVER'::text NOT NULL,
    last_run_started_at timestamp with time zone,
    last_run_finished_at timestamp with time zone,
    last_error_code text,
    CONSTRAINT rbac_state_directory_version_check CHECK ((directory_version >= 0)),
    CONSTRAINT rbac_state_max_directory_age_check CHECK ((max_directory_age > '00:00:00'::interval)),
    CONSTRAINT rbac_state_policy_version_check CHECK ((policy_version >= 0)),
    CONSTRAINT sync_state_last_run_status_check CHECK ((last_run_status = ANY (ARRAY['NEVER'::text, 'RUNNING'::text, 'SUCCEEDED'::text, 'FAILED'::text]))),
    CONSTRAINT sync_state_run_dates_check CHECK (((last_run_finished_at IS NULL) OR ((last_run_started_at IS NOT NULL) AND (last_run_finished_at >= last_run_started_at)))),
    CONSTRAINT sync_state_running_check CHECK (((last_run_status <> 'RUNNING'::text) OR ((last_run_started_at IS NOT NULL) AND (last_run_finished_at IS NULL))))
);


--
-- Name: TABLE sync_state; Type: COMMENT; Schema: rbac; Owner: -
--

COMMENT ON TABLE rbac.sync_state IS 'One tenant row: identity boundary, current sync status, last successful publication and freshness. Local policy never advances freshness.';


--
-- Name: COLUMN sync_state.last_successful_sync_at; Type: COMMENT; Schema: rbac; Owner: -
--

COMMENT ON COLUMN rbac.sync_state.last_successful_sync_at IS 'Timezone-aware instant. Database display and offset-free input use Asia/Singapore (UTC+08:00); preserve explicit offsets.';


--
-- Name: COLUMN sync_state.updated_at; Type: COMMENT; Schema: rbac; Owner: -
--

COMMENT ON COLUMN rbac.sync_state.updated_at IS 'Timezone-aware instant. Database display and offset-free input use Asia/Singapore (UTC+08:00); preserve explicit offsets.';


--
-- Name: COLUMN sync_state.last_run_started_at; Type: COMMENT; Schema: rbac; Owner: -
--

COMMENT ON COLUMN rbac.sync_state.last_run_started_at IS 'Timezone-aware instant. Database display and offset-free input use Asia/Singapore (UTC+08:00); preserve explicit offsets.';


--
-- Name: COLUMN sync_state.last_run_finished_at; Type: COMMENT; Schema: rbac; Owner: -
--

COMMENT ON COLUMN rbac.sync_state.last_run_finished_at IS 'Timezone-aware instant. Database display and offset-free input use Asia/Singapore (UTC+08:00); preserve explicit offsets.';


--
-- Name: users; Type: TABLE; Schema: rbac; Owner: -
--

CREATE TABLE rbac.users (
    tenant_id uuid NOT NULL,
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    entra_object_id uuid NOT NULL,
    display_name text,
    user_principal_name text,
    mail text,
    account_enabled boolean,
    directory_deleted_at timestamp with time zone,
    is_suspended boolean DEFAULT false NOT NULL,
    suspension_reason text,
    suspended_by_object_id uuid,
    last_synced_at timestamp with time zone,
    created_at timestamp with time zone DEFAULT transaction_timestamp() NOT NULL,
    updated_at timestamp with time zone DEFAULT transaction_timestamp() NOT NULL,
    CONSTRAINT users_check CHECK (((NOT is_suspended) OR (NULLIF(btrim(suspension_reason), ''::text) IS NOT NULL)))
);


--
-- Name: COLUMN users.directory_deleted_at; Type: COMMENT; Schema: rbac; Owner: -
--

COMMENT ON COLUMN rbac.users.directory_deleted_at IS 'Timezone-aware instant. Database display and offset-free input use Asia/Singapore (UTC+08:00); preserve explicit offsets.';


--
-- Name: COLUMN users.last_synced_at; Type: COMMENT; Schema: rbac; Owner: -
--

COMMENT ON COLUMN rbac.users.last_synced_at IS 'Timezone-aware instant. Database display and offset-free input use Asia/Singapore (UTC+08:00); preserve explicit offsets.';


--
-- Name: COLUMN users.created_at; Type: COMMENT; Schema: rbac; Owner: -
--

COMMENT ON COLUMN rbac.users.created_at IS 'Timezone-aware instant. Database display and offset-free input use Asia/Singapore (UTC+08:00); preserve explicit offsets.';


--
-- Name: COLUMN users.updated_at; Type: COMMENT; Schema: rbac; Owner: -
--

COMMENT ON COLUMN rbac.users.updated_at IS 'Timezone-aware instant. Database display and offset-free input use Asia/Singapore (UTC+08:00); preserve explicit offsets.';


--
-- Name: access_audit_events access_audit_events_pkey; Type: CONSTRAINT; Schema: rbac; Owner: -
--

ALTER TABLE ONLY rbac.access_audit_events
    ADD CONSTRAINT access_audit_events_pkey PRIMARY KEY (id);


--
-- Name: groups groups_pkey; Type: CONSTRAINT; Schema: rbac; Owner: -
--

ALTER TABLE ONLY rbac.groups
    ADD CONSTRAINT groups_pkey PRIMARY KEY (tenant_id, id);


--
-- Name: groups groups_tenant_id_entra_object_id_key; Type: CONSTRAINT; Schema: rbac; Owner: -
--

ALTER TABLE ONLY rbac.groups
    ADD CONSTRAINT groups_tenant_id_entra_object_id_key UNIQUE (tenant_id, entra_object_id);


--
-- Name: groups groups_tenant_id_id_source_key; Type: CONSTRAINT; Schema: rbac; Owner: -
--

ALTER TABLE ONLY rbac.groups
    ADD CONSTRAINT groups_tenant_id_id_source_key UNIQUE (tenant_id, id, source);


--
-- Name: memberships memberships_pkey; Type: CONSTRAINT; Schema: rbac; Owner: -
--

ALTER TABLE ONLY rbac.memberships
    ADD CONSTRAINT memberships_pkey PRIMARY KEY (tenant_id, group_id, user_id);


--
-- Name: sync_state rbac_state_pkey; Type: CONSTRAINT; Schema: rbac; Owner: -
--

ALTER TABLE ONLY rbac.sync_state
    ADD CONSTRAINT rbac_state_pkey PRIMARY KEY (tenant_id);


--
-- Name: role_assignments role_assignments_pkey; Type: CONSTRAINT; Schema: rbac; Owner: -
--

ALTER TABLE ONLY rbac.role_assignments
    ADD CONSTRAINT role_assignments_pkey PRIMARY KEY (tenant_id, id);


--
-- Name: roles roles_pkey; Type: CONSTRAINT; Schema: rbac; Owner: -
--

ALTER TABLE ONLY rbac.roles
    ADD CONSTRAINT roles_pkey PRIMARY KEY (tenant_id, id);


--
-- Name: roles roles_tenant_id_code_key; Type: CONSTRAINT; Schema: rbac; Owner: -
--

ALTER TABLE ONLY rbac.roles
    ADD CONSTRAINT roles_tenant_id_code_key UNIQUE (tenant_id, code);


--
-- Name: users users_pkey; Type: CONSTRAINT; Schema: rbac; Owner: -
--

ALTER TABLE ONLY rbac.users
    ADD CONSTRAINT users_pkey PRIMARY KEY (tenant_id, id);


--
-- Name: users users_tenant_id_entra_object_id_key; Type: CONSTRAINT; Schema: rbac; Owner: -
--

ALTER TABLE ONLY rbac.users
    ADD CONSTRAINT users_tenant_id_entra_object_id_key UNIQUE (tenant_id, entra_object_id);


--
-- Name: access_audit_tenant_time_idx; Type: INDEX; Schema: rbac; Owner: -
--

CREATE INDEX access_audit_tenant_time_idx ON rbac.access_audit_events USING btree (tenant_id, occurred_at DESC);


--
-- Name: groups_local_name_uq; Type: INDEX; Schema: rbac; Owner: -
--

CREATE UNIQUE INDEX groups_local_name_uq ON rbac.groups USING btree (tenant_id, lower(display_name)) WHERE (source = 'LOCAL'::text);


--
-- Name: memberships_user_idx; Type: INDEX; Schema: rbac; Owner: -
--

CREATE INDEX memberships_user_idx ON rbac.memberships USING btree (tenant_id, user_id, group_id);


--
-- Name: role_assignments_expiry_idx; Type: INDEX; Schema: rbac; Owner: -
--

CREATE INDEX role_assignments_expiry_idx ON rbac.role_assignments USING btree (tenant_id, expires_at) WHERE (expires_at IS NOT NULL);


--
-- Name: role_assignments_group_uq; Type: INDEX; Schema: rbac; Owner: -
--

CREATE UNIQUE INDEX role_assignments_group_uq ON rbac.role_assignments USING btree (tenant_id, group_id, role_id) WHERE (group_id IS NOT NULL);


--
-- Name: role_assignments_role_idx; Type: INDEX; Schema: rbac; Owner: -
--

CREATE INDEX role_assignments_role_idx ON rbac.role_assignments USING btree (tenant_id, role_id);


--
-- Name: role_assignments_user_uq; Type: INDEX; Schema: rbac; Owner: -
--

CREATE UNIQUE INDEX role_assignments_user_uq ON rbac.role_assignments USING btree (tenant_id, user_id, role_id) WHERE (user_id IS NOT NULL);


--
-- Name: access_audit_events access_audit_append_only; Type: TRIGGER; Schema: rbac; Owner: -
--

CREATE TRIGGER access_audit_append_only BEFORE DELETE OR UPDATE ON rbac.access_audit_events FOR EACH ROW EXECUTE FUNCTION rbac.reject_audit_mutation();


--
-- Name: groups audit_change; Type: TRIGGER; Schema: rbac; Owner: -
--

CREATE TRIGGER audit_change AFTER INSERT OR DELETE OR UPDATE ON rbac.groups FOR EACH ROW EXECUTE FUNCTION rbac.audit_change();


--
-- Name: memberships audit_change; Type: TRIGGER; Schema: rbac; Owner: -
--

CREATE TRIGGER audit_change AFTER INSERT OR DELETE OR UPDATE ON rbac.memberships FOR EACH ROW EXECUTE FUNCTION rbac.audit_change();


--
-- Name: role_assignments audit_change; Type: TRIGGER; Schema: rbac; Owner: -
--

CREATE TRIGGER audit_change AFTER INSERT OR DELETE OR UPDATE ON rbac.role_assignments FOR EACH ROW EXECUTE FUNCTION rbac.audit_change();


--
-- Name: roles audit_change; Type: TRIGGER; Schema: rbac; Owner: -
--

CREATE TRIGGER audit_change AFTER INSERT OR DELETE OR UPDATE ON rbac.roles FOR EACH ROW EXECUTE FUNCTION rbac.audit_change();


--
-- Name: sync_state audit_change; Type: TRIGGER; Schema: rbac; Owner: -
--

CREATE TRIGGER audit_change AFTER INSERT OR DELETE OR UPDATE ON rbac.sync_state FOR EACH ROW EXECUTE FUNCTION rbac.audit_change();


--
-- Name: users audit_change; Type: TRIGGER; Schema: rbac; Owner: -
--

CREATE TRIGGER audit_change AFTER INSERT OR DELETE OR UPDATE ON rbac.users FOR EACH ROW EXECUTE FUNCTION rbac.audit_change();


--
-- Name: groups protect_directory_identity; Type: TRIGGER; Schema: rbac; Owner: -
--

CREATE TRIGGER protect_directory_identity BEFORE UPDATE ON rbac.groups FOR EACH ROW EXECUTE FUNCTION rbac.protect_directory_identity();


--
-- Name: users protect_directory_identity; Type: TRIGGER; Schema: rbac; Owner: -
--

CREATE TRIGGER protect_directory_identity BEFORE UPDATE ON rbac.users FOR EACH ROW EXECUTE FUNCTION rbac.protect_directory_identity();


--
-- Name: groups touch_updated_at; Type: TRIGGER; Schema: rbac; Owner: -
--

CREATE TRIGGER touch_updated_at BEFORE UPDATE ON rbac.groups FOR EACH ROW EXECUTE FUNCTION rbac.touch_updated_at();


--
-- Name: memberships touch_updated_at; Type: TRIGGER; Schema: rbac; Owner: -
--

CREATE TRIGGER touch_updated_at BEFORE UPDATE ON rbac.memberships FOR EACH ROW EXECUTE FUNCTION rbac.touch_updated_at();


--
-- Name: role_assignments touch_updated_at; Type: TRIGGER; Schema: rbac; Owner: -
--

CREATE TRIGGER touch_updated_at BEFORE UPDATE ON rbac.role_assignments FOR EACH ROW EXECUTE FUNCTION rbac.touch_updated_at();


--
-- Name: roles touch_updated_at; Type: TRIGGER; Schema: rbac; Owner: -
--

CREATE TRIGGER touch_updated_at BEFORE UPDATE ON rbac.roles FOR EACH ROW EXECUTE FUNCTION rbac.touch_updated_at();


--
-- Name: sync_state touch_updated_at; Type: TRIGGER; Schema: rbac; Owner: -
--

CREATE TRIGGER touch_updated_at BEFORE UPDATE ON rbac.sync_state FOR EACH ROW EXECUTE FUNCTION rbac.touch_updated_at();


--
-- Name: users touch_updated_at; Type: TRIGGER; Schema: rbac; Owner: -
--

CREATE TRIGGER touch_updated_at BEFORE UPDATE ON rbac.users FOR EACH ROW EXECUTE FUNCTION rbac.touch_updated_at();


--
-- Name: access_audit_events access_audit_events_tenant_id_fkey; Type: FK CONSTRAINT; Schema: rbac; Owner: -
--

ALTER TABLE ONLY rbac.access_audit_events
    ADD CONSTRAINT access_audit_events_tenant_id_fkey FOREIGN KEY (tenant_id) REFERENCES rbac.sync_state(tenant_id);


--
-- Name: groups groups_tenant_id_fkey; Type: FK CONSTRAINT; Schema: rbac; Owner: -
--

ALTER TABLE ONLY rbac.groups
    ADD CONSTRAINT groups_tenant_id_fkey FOREIGN KEY (tenant_id) REFERENCES rbac.sync_state(tenant_id);


--
-- Name: memberships memberships_tenant_id_group_id_source_fkey; Type: FK CONSTRAINT; Schema: rbac; Owner: -
--

ALTER TABLE ONLY rbac.memberships
    ADD CONSTRAINT memberships_tenant_id_group_id_source_fkey FOREIGN KEY (tenant_id, group_id, source) REFERENCES rbac.groups(tenant_id, id, source);


--
-- Name: memberships memberships_tenant_id_user_id_fkey; Type: FK CONSTRAINT; Schema: rbac; Owner: -
--

ALTER TABLE ONLY rbac.memberships
    ADD CONSTRAINT memberships_tenant_id_user_id_fkey FOREIGN KEY (tenant_id, user_id) REFERENCES rbac.users(tenant_id, id);


--
-- Name: role_assignments role_assignments_tenant_id_fkey; Type: FK CONSTRAINT; Schema: rbac; Owner: -
--

ALTER TABLE ONLY rbac.role_assignments
    ADD CONSTRAINT role_assignments_tenant_id_fkey FOREIGN KEY (tenant_id) REFERENCES rbac.sync_state(tenant_id);


--
-- Name: role_assignments role_assignments_tenant_id_group_id_fkey; Type: FK CONSTRAINT; Schema: rbac; Owner: -
--

ALTER TABLE ONLY rbac.role_assignments
    ADD CONSTRAINT role_assignments_tenant_id_group_id_fkey FOREIGN KEY (tenant_id, group_id) REFERENCES rbac.groups(tenant_id, id);


--
-- Name: role_assignments role_assignments_tenant_id_role_id_fkey; Type: FK CONSTRAINT; Schema: rbac; Owner: -
--

ALTER TABLE ONLY rbac.role_assignments
    ADD CONSTRAINT role_assignments_tenant_id_role_id_fkey FOREIGN KEY (tenant_id, role_id) REFERENCES rbac.roles(tenant_id, id);


--
-- Name: role_assignments role_assignments_tenant_id_user_id_fkey; Type: FK CONSTRAINT; Schema: rbac; Owner: -
--

ALTER TABLE ONLY rbac.role_assignments
    ADD CONSTRAINT role_assignments_tenant_id_user_id_fkey FOREIGN KEY (tenant_id, user_id) REFERENCES rbac.users(tenant_id, id);


--
-- Name: roles roles_tenant_id_fkey; Type: FK CONSTRAINT; Schema: rbac; Owner: -
--

ALTER TABLE ONLY rbac.roles
    ADD CONSTRAINT roles_tenant_id_fkey FOREIGN KEY (tenant_id) REFERENCES rbac.sync_state(tenant_id);


--
-- Name: users users_tenant_id_fkey; Type: FK CONSTRAINT; Schema: rbac; Owner: -
--

ALTER TABLE ONLY rbac.users
    ADD CONSTRAINT users_tenant_id_fkey FOREIGN KEY (tenant_id) REFERENCES rbac.sync_state(tenant_id);


--
-- PostgreSQL database dump complete
--

\unrestrict yUwmamXozfj69YjbPf0MBy4GnbPut95aIdRwrGM9dMjpbedccDXj0LSNewbDjMe

