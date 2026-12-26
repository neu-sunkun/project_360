package com.uobkh.workflowplatform.delegation;

import com.uobkh.workflowplatform.directory.*;
import org.junit.jupiter.api.*;
import org.springframework.test.web.servlet.MockMvc;
import java.util.*;
import static com.uobkh.workflowplatform.delegation.DelegationModels.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

class DelegationPeriodControllerTest {
    UserDirectory directory=mock(UserDirectory.class);
    DelegationRepository repo=mock(DelegationRepository.class);
    DelegationAuthorization auth=mock(DelegationAuthorization.class);
    MockMvc mvc;
    @BeforeEach void setup(){
        when(auth.require(any(),any())).thenReturn("self");
        when(directory.profile("self")).thenReturn(new DirectoryProfile("self","Fixture Self",null,true,"Singapore","Fixture Department","Member"));
        when(directory.departmentUsers("Fixture Department","",null)).thenReturn(new UserDirectory.ProfilePage(List.of(
                new DirectoryProfile("self","Fixture Self",null,true,"Singapore","Fixture Department","Member"),
                new DirectoryProfile("other","Fixture Other",null,true,"Singapore","Fixture Department","Member")),null));
        when(repo.departmentPeriods(anySet(),any(),anyInt(),anyInt())).thenReturn(new Page<>(List.of(),0,0,25));
        when(repo.periods(anyString(),any(),anyInt(),anyInt())).thenReturn(new Page<>(List.of(),0,0,25));
        mvc=org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(new DelegationController(mock(DelegationService.class),repo,auth,new DelegationVisibility(directory)))
                .setControllerAdvice(new com.uobkh.workflowplatform.common.api.GlobalExceptionHandler()).build();
    }
    @Test void bindsDepartmentFiltersAndScopesBeforeRepositoryAccess()throws Exception{
        var response=mvc.perform(get("/api/v1/delegation/department-periods")
                .param("page","1").param("size","25").param("fromDate","2026-10-20").param("toDate","2026-10-25").param("status","ENDED").param("search","Fixture"))
                .andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(200);
        verify(repo).departmentPeriods(eq(Set.of("other")),eq(new PeriodFilter(java.time.LocalDate.of(2026,10,20),java.time.LocalDate.of(2026,10,25),"ENDED","Fixture")),eq(1),eq(25));
    }
    @Test void invalidSizesAndFiltersNeverQueryTheRepository()throws Exception{
        for(String[] input:List.of(new String[]{"size","26"},new String[]{"size","0"},new String[]{"page","-1"},new String[]{"status","UNKNOWN"})){
            assertThat(mvc.perform(get("/api/v1/delegation/department-periods").header("X-User-Roles","hod").param(input[0],input[1])).andReturn().getResponse().getStatus()).isEqualTo(400);
        }
        assertThat(mvc.perform(get("/api/v1/delegation/periods").param("fromDate","2026-10-25").param("toDate","2026-10-20")).andReturn().getResponse().getStatus()).isEqualTo(400);
        verifyNoInteractions(repo,directory);
    }
    @Test void ownReadNeedsNoDirectoryAndUnverifiedDepartmentReadsFailClosed()throws Exception{
        assertThat(mvc.perform(get("/api/v1/delegation/periods")).andReturn().getResponse().getStatus()).isEqualTo(200);
        verifyNoInteractions(directory);
        when(directory.profile("self")).thenReturn(new DirectoryProfile("self","Fixture",null,true,"Singapore","","Member"));
        assertThat(mvc.perform(get("/api/v1/delegation/department-periods").header("X-User-Roles","superadmin")).andReturn().getResponse().getStatus()).isEqualTo(403);
        verify(repo,never()).departmentPeriods(anySet(),any(),anyInt(),anyInt());
    }
    @Test void bothDepartmentRoutesAllowOrdinaryUsersButNotOwnerOrDepartmentOverride()throws Exception{
        for(String path:List.of("/api/v1/delegation/department-periods","/api/v1/delegation/periods?department=true")){
            assertThat(mvc.perform(get(path).param("departmentName","Other department")).andReturn().getResponse().getStatus()).isEqualTo(200);
        }
        verify(repo,times(2)).departmentPeriods(eq(Set.of("other")),any(),eq(0),eq(25));
        assertThat(mvc.perform(get("/api/v1/delegation/periods").param("department","true").param("ownerId","foreign")).andReturn().getResponse().getStatus()).isEqualTo(400);
        assertThat(mvc.perform(get("/api/v1/delegation/periods").param("ownerId","other")).andReturn().getResponse().getStatus()).isEqualTo(403);
        assertThat(mvc.perform(get("/api/v1/delegation/attention").param("ownerId","other")).andReturn().getResponse().getStatus()).isEqualTo(403);
        assertThat(mvc.perform(get("/api/v1/delegation/audit").param("ownerId","other")).andReturn().getResponse().getStatus()).isEqualTo(403);
        assertThat(mvc.perform(get("/api/v1/delegation/audit/export").param("ownerId","other")).andReturn().getResponse().getStatus()).isEqualTo(403);
        assertThat(mvc.perform(get("/api/v1/delegation/users")).andReturn().getResponse().getStatus()).isEqualTo(403);
    }
    @Test void unauthenticatedAndDirectoryFailureCannotReadDepartmentRecords()throws Exception{
        when(auth.require(any(),any())).thenThrow(new com.uobkh.workflowplatform.common.api.ApiException(org.springframework.http.HttpStatus.UNAUTHORIZED,"DELEGATION_TOKEN_REQUIRED","Verified user required"));
        assertThat(mvc.perform(get("/api/v1/delegation/department-periods")).andReturn().getResponse().getStatus()).isEqualTo(401);
        verifyNoInteractions(repo,directory);
        doReturn("self").when(auth).require(any(),any());
        when(directory.profile("self")).thenThrow(new com.uobkh.workflowplatform.common.api.ApiException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,"DIRECTORY_UNAVAILABLE","Fixture outage"));
        assertThat(mvc.perform(get("/api/v1/delegation/department-periods")).andReturn().getResponse().getStatus()).isEqualTo(503);
        verifyNoInteractions(repo);
    }
}
