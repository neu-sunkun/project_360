package com.uobkh.workflowplatform.caseinteraction;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.uobkh.workflowplatform.directory.*;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class CaseNotificationRecipientsTest {
    private static final String TENANT="11111111-1111-4111-8111-111111111111";
    private static final String ALICE="entra-"+TENANT+"-aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";
    private static final String BOB="entra-"+TENANT+"-bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb";
    @Test void assignedUserTakesPriorityOverEveryCandidateGroup() throws Exception {
        var directory=mock(UserDirectory.class);
        var resolver=new CaseNotificationRecipients(directory,new ObjectMapper(),"{}");
        assertThat(resolver.resolve(ALICE,List.of("managers"))).containsExactly(
                new CaseNotificationRecipients.Recipient("entra","aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",TENANT));
        verifyNoInteractions(directory);
    }
    @Test void expandsMappedGroupsDeduplicatesAndExcludesDisabledUsers() throws Exception {
        var directory=mock(UserDirectory.class);
        when(directory.groupMembers("group-a")).thenReturn(List.of(new DirectoryUser(ALICE,"Alice",null,true),new DirectoryUser(BOB,"Bob",null,true)));
        when(directory.groupMembers("group-b")).thenReturn(List.of(new DirectoryUser(ALICE,"Alice",null,true),new DirectoryUser("disabled","Disabled",null,false)));
        var resolver=new CaseNotificationRecipients(directory,new ObjectMapper(),"{\"managers\":\"group-a\",\"reviewers\":\"group-b\"}");
        assertThat(resolver.resolve(null,List.of("reviewers","managers","managers"))).hasSize(2);
        verify(directory,times(1)).groupMembers("group-a");
        verify(directory,times(1)).groupMembers("group-b");
    }
    @Test void neverUsesAnEmailOrDefaultActorAsAnAuthenticatedRecipient() throws Exception {
        var resolver=new CaseNotificationRecipients(mock(UserDirectory.class),new ObjectMapper(),"{}");
        for (String value : List.of("local-user","workbench-user","alice@example.test"))
            assertThatThrownBy(()->resolver.resolve(value,List.of("managers"))).hasMessageContaining("UNMAPPED");
    }
}
