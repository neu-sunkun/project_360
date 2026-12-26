package com.uobkh.pif.portal;

import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class PortalAccessRepository {
    public record OrderState(UUID id,String reference,String businessStatus) { }
    private final JdbcClient db;
    public PortalAccessRepository(JdbcClient db) { this.db = db; }
    public Optional<String> scope(UUID tenant, UUID object, String portal) {
        return db.sql("SELECT scope_key FROM portal_identity WHERE tenant_id=:t AND object_id=:o AND portal=:p AND enabled FOR SHARE")
                .param("t", tenant).param("o", object).param("p", portal).query(String.class).optional();
    }
    public boolean ownsOrder(UUID id, String tr) {
        return db.sql("SELECT EXISTS(SELECT 1 FROM pif_order WHERE id=:id AND tr_code=:tr)")
                .param("id", id).param("tr", tr).query(Boolean.class).single();
    }
    public java.util.List<UUID> orders(String tr, String status, int page, int size) {
        return orderStates(tr,status,page,size).stream().map(OrderState::id).toList();
    }
    public java.util.List<OrderState> orderStates(String tr,String status,int page,int size) {
        return db.sql("SELECT o.id,s.reference,s.business_status FROM pif_order o JOIN portal_order_state s ON s.id=o.id JOIN inbound_email e ON e.id=o.inbound_email_id WHERE o.tr_code=:tr AND (:s='' OR s.business_status=:s OR o.status=:s) ORDER BY e.received_at DESC,o.id DESC LIMIT :n OFFSET :off")
                .param("tr", tr).param("s", status).param("n", size).param("off", Math.multiplyExact(page,size))
                .query((r,i)->new OrderState(r.getObject("id",UUID.class),r.getString("reference"),r.getString("business_status"))).list();
    }
    public OrderState orderState(UUID id) {
        return db.sql("SELECT id,reference,business_status FROM portal_order_state WHERE id=:id").param("id",id)
                .query((r,i)->new OrderState(r.getObject("id",UUID.class),r.getString("reference"),r.getString("business_status"))).single();
    }
    public long count(String tr, String status) {
        return db.sql("SELECT count(*) FROM pif_order o JOIN portal_order_state s ON s.id=o.id WHERE o.tr_code=:tr AND (:s='' OR s.business_status=:s OR o.status=:s)")
                .param("tr",tr).param("s",status).query(Long.class).single();
    }
}
