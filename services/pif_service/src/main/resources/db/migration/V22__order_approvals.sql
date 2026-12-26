-- EKS dev test stage after the send: the EAM / client approval of a SENT order, recorded by the tester through the
-- dev-only /api/pif-test/approvals API and then delivered to the workflow's approval task. One per order and kind.
CREATE TABLE pif_order_approval (
    order_id    UUID         NOT NULL REFERENCES pif_order(id),
    kind        VARCHAR(10)  NOT NULL CHECK (kind IN ('EAM', 'CLIENT')),
    approved_by VARCHAR(320) NOT NULL,
    approved_at TIMESTAMPTZ  NOT NULL,
    PRIMARY KEY (order_id, kind)
);

-- The approval decisions are delivered like the others, to the waiting approval task occurrence.
ALTER TABLE pif_workflow_decision DROP CONSTRAINT pif_workflow_decision_decision_check;
ALTER TABLE pif_workflow_decision ADD CONSTRAINT pif_workflow_decision_decision_check
    CHECK (decision IN ('SUBMIT', 'RETURN', 'CORRECT', 'OPS_RETRY', 'OPS_MARK_HANDLED', 'OPS_CANCEL',
                        'EAM_APPROVE', 'CLIENT_APPROVE'));

-- The pending scan reads the most recently sent orders first.
CREATE INDEX ix_pif_order_sent ON pif_order (sent_at DESC) WHERE status = 'SENT';
