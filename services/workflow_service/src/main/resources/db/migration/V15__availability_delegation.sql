CREATE TABLE delegation_user_lock (owner_id VARCHAR(120) PRIMARY KEY);
CREATE TABLE unavailable_period (
    id UUID PRIMARY KEY, owner_id VARCHAR(120) NOT NULL, owner_name VARCHAR(200) NOT NULL,
    from_date DATE NOT NULL, to_date DATE NOT NULL, zone_id VARCHAR(40) NOT NULL DEFAULT 'Asia/Singapore',
    cancelled BOOLEAN NOT NULL DEFAULT FALSE, revision BIGINT NOT NULL DEFAULT 1,
    lifecycle VARCHAR(20) NOT NULL DEFAULT 'SCHEDULED', next_scan_at TIMESTAMP WITH TIME ZONE NOT NULL,
    scan_offset INTEGER NOT NULL DEFAULT 0, created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL, CHECK (from_date<=to_date)
);
CREATE INDEX ix_unavailable_owner_dates ON unavailable_period(owner_id,from_date,to_date);
CREATE INDEX ix_unavailable_scan ON unavailable_period(next_scan_at,id);
CREATE TABLE delegation_rule (
    id UUID PRIMARY KEY, period_id UUID NOT NULL REFERENCES unavailable_period(id),
    owner_id VARCHAR(120) NOT NULL, delegate_id VARCHAR(120) NOT NULL,
    delegate_name VARCHAR(200) NOT NULL, group_id UUID NOT NULL, group_name VARCHAR(256) NOT NULL,
    country VARCHAR(128) NOT NULL, department VARCHAR(128) NOT NULL, retired BOOLEAN NOT NULL DEFAULT FALSE,
    revision BIGINT NOT NULL, CHECK (owner_id<>delegate_id)
);
CREATE INDEX ix_delegation_rule_period ON delegation_rule(period_id,retired);
CREATE INDEX ix_delegation_rule_delegate ON delegation_rule(delegate_id,retired);
CREATE TABLE delegation_task_transfer (
    task_id VARCHAR(64) PRIMARY KEY, rule_id UUID NOT NULL REFERENCES delegation_rule(id),
    period_id UUID NOT NULL REFERENCES unavailable_period(id), original_assignee VARCHAR(120) NOT NULL,
    effective_assignee VARCHAR(120) NOT NULL, task_name VARCHAR(255), task_action VARCHAR(30) NOT NULL,
    process_instance_id VARCHAR(64), root_process_instance_id VARCHAR(64), business_key VARCHAR(255),
    status VARCHAR(30) NOT NULL, updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    next_check_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CHECK(status IN ('ACTIVE','RETURNED','COMPLETED','SUPERSEDED','NEEDS_ATTENTION'))
);
CREATE INDEX ix_delegation_transfer_period ON delegation_task_transfer(period_id,status,task_id);
CREATE TABLE delegation_work (
    id UUID PRIMARY KEY, task_id VARCHAR(64) NOT NULL, status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    attempts INTEGER NOT NULL DEFAULT 0, available_at TIMESTAMP WITH TIME ZONE NOT NULL,
    lease_token UUID, locked_until TIMESTAMP WITH TIME ZONE, last_error VARCHAR(100),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX ix_delegation_work_due ON delegation_work(status,available_at,created_at);
CREATE TABLE delegation_audit_event (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY, event_id UUID UNIQUE NOT NULL,
    occurred_at TIMESTAMP WITH TIME ZONE NOT NULL, actor_id VARCHAR(120) NOT NULL, actor_name VARCHAR(200) NOT NULL,
    owner_id VARCHAR(120) NOT NULL, owner_name VARCHAR(200) NOT NULL, delegate_id VARCHAR(120), delegate_name VARCHAR(200),
    period_id UUID, rule_id UUID, action VARCHAR(60) NOT NULL, outcome VARCHAR(30) NOT NULL,
    task_id VARCHAR(64), task_name VARCHAR(255), process_instance_id VARCHAR(64), root_process_instance_id VARCHAR(64),
    business_key VARCHAR(255), trace_id VARCHAR(100), reason VARCHAR(500), summary VARCHAR(1000) NOT NULL,
    before_values TEXT NOT NULL, after_values TEXT NOT NULL
);
CREATE INDEX ix_delegation_audit_owner ON delegation_audit_event(owner_id,occurred_at DESC,id DESC);
CREATE INDEX ix_delegation_audit_delegate ON delegation_audit_event(delegate_id,occurred_at DESC,id DESC);
CREATE INDEX ix_delegation_audit_period ON delegation_audit_event(period_id,occurred_at DESC,id DESC);
CREATE INDEX ix_delegation_audit_task ON delegation_audit_event(task_id,occurred_at DESC,id DESC);
CREATE INDEX ix_delegation_audit_business ON delegation_audit_event(business_key,occurred_at DESC,id DESC);
CREATE INDEX ix_delegation_audit_time ON delegation_audit_event(occurred_at DESC,id DESC);
CREATE INDEX ix_delegation_audit_actor ON delegation_audit_event(actor_id,occurred_at DESC,id DESC);
CREATE INDEX ix_delegation_audit_execution ON delegation_audit_event(process_instance_id,occurred_at DESC,id DESC);
CREATE INDEX ix_delegation_audit_root ON delegation_audit_event(root_process_instance_id,occurred_at DESC,id DESC);
CREATE INDEX ix_delegation_transfer_check ON delegation_task_transfer(status,next_check_at,task_id);
CREATE TABLE delegation_alert_outbox (
    id UUID PRIMARY KEY, event_id UUID NOT NULL, recipient_id VARCHAR(120) NOT NULL,
    title VARCHAR(120) NOT NULL, preview VARCHAR(240) NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING', attempts INTEGER NOT NULL DEFAULT 0,
    available_at TIMESTAMP WITH TIME ZONE NOT NULL, lease_token UUID, locked_until TIMESTAMP WITH TIME ZONE,
    last_error VARCHAR(100), UNIQUE(event_id,recipient_id)
);
CREATE INDEX ix_delegation_alert_due ON delegation_alert_outbox(status,available_at);
