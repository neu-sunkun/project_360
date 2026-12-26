CREATE TABLE application.approval_vote_stage (
    id varchar(64) PRIMARY KEY,
    root_process_id varchar(64) NOT NULL,
    process_id varchar(64) NOT NULL,
    activity_id varchar(255) NOT NULL,
    activity_name varchar(255),
    group_id varchar(120) NOT NULL,
    group_name varchar(120) NOT NULL,
    creator_id varchar(120),
    approvals_required integer NOT NULL CHECK (approvals_required BETWEEN 1 AND 100),
    rejections_required integer NOT NULL CHECK (rejections_required BETWEEN 1 AND 100),
    status varchar(20) NOT NULL CHECK (status IN ('PENDING','BLOCKED','APPROVED','REJECTED')),
    blocked_reason varchar(255),
    blocked_task_id varchar(64) UNIQUE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    decided_at TIMESTAMP WITH TIME ZONE
);
CREATE INDEX approval_vote_stage_root ON application.approval_vote_stage(root_process_id, created_at, id);
CREATE TABLE application.approval_vote_member (
    stage_id varchar(64) NOT NULL REFERENCES application.approval_vote_stage(id),
    user_id varchar(120) NOT NULL,
    user_name varchar(255) NOT NULL,
    task_id varchar(64) UNIQUE,
    PRIMARY KEY (stage_id, user_id)
);
CREATE TABLE application.approval_vote (
    stage_id varchar(64) NOT NULL,
    user_id varchar(120) NOT NULL,
    task_id varchar(64) NOT NULL UNIQUE,
    approved boolean NOT NULL,
    comment varchar(2000) NOT NULL,
    voted_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (stage_id, user_id),
    FOREIGN KEY (stage_id, user_id) REFERENCES application.approval_vote_member(stage_id, user_id)
);
