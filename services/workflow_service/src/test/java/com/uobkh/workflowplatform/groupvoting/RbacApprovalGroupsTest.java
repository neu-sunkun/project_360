package com.uobkh.workflowplatform.groupvoting;
import com.uobkh.workflowplatform.access.WorkbenchRbac;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.test.util.ReflectionTestUtils;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
class RbacApprovalGroupsTest {
    @Test void pausedRecoveryAcceptsStableRbacIdsAndRejectsArbitraryValues(){
        try(var factory=jakarta.validation.Validation.buildDefaultValidatorFactory()){
            var validator=factory.getValidator();
            assertThat(validator.validate(new GroupVotingRecovery.ChangeGroup("stage","rbac-11111111-1111-4111-8111-111111111111","Correction"))).isEmpty();
            assertThat(validator.validate(new GroupVotingRecovery.ChangeGroup("stage","untrusted-group","Correction"))).isNotEmpty();
        }
    }
    @Test void newSelectionsUseRbacAndMembershipIsResolvedByStableId()throws Exception{
        var groups=new ApprovalGroups("",new DefaultResourceLoader());var rbac=mock(WorkbenchRbac.class);ReflectionTestUtils.setField(groups,"rbac",rbac);
        String id="11111111-1111-4111-8111-111111111111";
        when(rbac.group(id)).thenReturn(new WorkbenchRbac.Group(id,"Approvers",List.of(new WorkbenchRbac.Member("user-a","A"))));
        assertThat(groups.require("rbac-"+id).members()).containsExactly("user-a");
        assertThat(groups.summary("rbac-"+id)).isEqualTo(new ApprovalGroups.Summary("rbac-"+id,"Approvers",1));
        when(rbac.group(id)).thenReturn(new WorkbenchRbac.Group(id,"Renamed group",List.of(new WorkbenchRbac.Member("user-b","B"))));
        assertThat(groups.require("rbac-"+id).members()).containsExactly("user-b");
        var results=List.of(Map.of("id",id,"name","Approvers"));when(rbac.groups("Appro",2,50)).thenReturn(results);
        assertThat(groups.search("Appro",2,50)).isSameAs(results);
    }
}
