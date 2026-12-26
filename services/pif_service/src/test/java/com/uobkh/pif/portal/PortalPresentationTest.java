package com.uobkh.pif.portal;

import com.uobkh.pif.order.OrderDtos;
import com.uobkh.pif.order.PifOrder;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.assertThat;

class PortalPresentationTest {
    @Test void detailRetainsExistingFlatContractWithAdditiveReferenceAndStage() {
        var id=UUID.randomUUID();
        var detail=new OrderDtos.OrderDetail(id,PifOrder.Status.RECEIVED,1,null,null,null,null,
                "SYN-TR","Synthetic TR","tr@example.com",null,List.of(),List.of(),List.of(),null,
                List.of(),false,null,null,null,null,null,null,List.of());
        var json=JsonMapper.builder().build().valueToTree(new PortalService.TrDetail(detail,"PIF-2026-11-0001","AWAITING_REVIEW"));
        assertThat(json.get("id").asString()).isEqualTo(id.toString());
        assertThat(json.get("reference").asString()).isEqualTo("PIF-2026-11-0001");
        assertThat(json.get("businessStatus").asString()).isEqualTo("AWAITING_REVIEW");
        assertThat(json.has("order")).isFalse();
    }
}
