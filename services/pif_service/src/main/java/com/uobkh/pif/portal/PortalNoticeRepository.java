package com.uobkh.pif.portal;

import com.uobkh.pif.order.PifOrder;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class PortalNoticeRepository {
    public record Notice(UUID id, UUID orderId, int version, String account, String client, String product,
                         Instant queuedAt, Instant acceptedAt,String reference,Instant receivedAt) { }
    // Owner-run synthetic samples can append revised snapshots without rewriting old evidence.
    // Real business notices retain every sent version.
    private static final String CURRENT_SAMPLE = """
            AND (e.mailbox_ref NOT LIKE 'local-status-sql-sample:v1:%'
                 AND e.mailbox_ref NOT LIKE 'local-eam-sql-sample:v1:%'
                 AND e.mailbox_ref NOT LIKE 'local-sql-sample:v1:%'
                 OR n.order_version=o.version)
            """;
    private final JdbcClient db;
    public PortalNoticeRepository(JdbcClient db) { this.db=db; }
    /** Called inside the existing send transaction. No backfill and no inference of firm from email/domain. */
    public void capture(PifOrder order, Instant now) {
        // A notice belongs to the order's TR. With no resolved TR (an EKS dev test order) there is no owner to match.
        if(order.trCode()==null || order.trCode().isBlank()) return;
        for(var client:order.clients()) {
            if(!client.registered() || !order.trCode().equals(client.trCode())) continue;
            db.sql("""
                INSERT INTO portal_notice(id,order_id,order_version,account_number,firm_key,client_name,product,queued_at)
                SELECT :id,:order,:version,account_number,firm_key,:name,:product,:now
                FROM portal_account_firm WHERE account_number=:account
                ON CONFLICT(order_id,order_version,account_number) DO NOTHING
                """).param("id",UUID.randomUUID()).param("order",order.id()).param("version",order.version())
                    .param("name",Objects.toString(client.name(),client.accountNumber()))
                    .param("product",Objects.toString(order.value("product"),""))
                    .param("now",Timestamp.from(now)).param("account",client.accountNumber()).update();
        }
    }
    public List<Notice> list(String firm, boolean accepted, int page, int size) {
        return db.sql("""
            SELECT n.*,a.accepted_at,o.reference,e.received_at FROM portal_notice n JOIN pif_order o ON o.id=n.order_id
            JOIN inbound_email e ON e.id=o.inbound_email_id LEFT JOIN portal_acceptance a ON a.notice_id=n.id
            WHERE n.firm_key=:f AND ((a.notice_id IS NOT NULL)=:accepted)
            """+CURRENT_SAMPLE+" ORDER BY e.received_at DESC,n.id DESC LIMIT :size OFFSET :off")
                .param("f",firm).param("accepted",accepted).param("size",size).param("off",Math.multiplyExact(page,size))
                .query((r,i)->new Notice(r.getObject("id",UUID.class),r.getObject("order_id",UUID.class),r.getInt("order_version"),
                        r.getString("account_number"),r.getString("client_name"),r.getString("product"),r.getTimestamp("queued_at").toInstant(),
                        r.getTimestamp("accepted_at")==null?null:r.getTimestamp("accepted_at").toInstant(),r.getString("reference"),
                        r.getTimestamp("received_at").toInstant())).list();
    }
    public long count(String firm,boolean accepted) {
        return db.sql("""
            SELECT count(*) FROM portal_notice n JOIN pif_order o ON o.id=n.order_id
            JOIN inbound_email e ON e.id=o.inbound_email_id LEFT JOIN portal_acceptance a ON a.notice_id=n.id
            WHERE n.firm_key=:f AND ((a.notice_id IS NOT NULL)=:accepted)
            """+CURRENT_SAMPLE).param("f",firm).param("accepted",accepted).query(Long.class).single();
    }
    public Optional<UUID> orderForFirm(UUID notice,String firm,int version) {
        return db.sql("SELECT n.order_id FROM portal_notice n JOIN pif_order o ON o.id=n.order_id JOIN inbound_email e ON e.id=o.inbound_email_id WHERE n.id=:id AND n.firm_key=:f AND n.order_version=:v "+CURRENT_SAMPLE)
                .param("id",notice).param("f",firm).param("v",version).query(UUID.class).optional();
    }
    public boolean accept(UUID notice,PortalAuthentication.Actor actor,Instant now) {
        return db.sql("""
            INSERT INTO portal_acceptance(notice_id,tenant_id,object_id,accepted_at) VALUES(:n,:t,:o,:now)
            ON CONFLICT(notice_id) DO NOTHING
            """).param("n",notice).param("t",actor.tenant()).param("o",actor.object()).param("now",Timestamp.from(now)).update()==1;
    }
}
