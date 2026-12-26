package com.uobkh.workflowplatform.delegation;

import com.uobkh.workflowplatform.directory.*;
import com.uobkh.workflowplatform.common.api.ApiException;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class DelegationVisibilityTest {
    final UserDirectory directory=mock(UserDirectory.class);
    final DelegationVisibility visibility=new DelegationVisibility(directory);
    DirectoryProfile profile(String id,String department){return new DirectoryProfile(id,id,null,true,"Singapore",department,"Member");}
    @Test void personalReadsDoNotDependOnDepartmentOrDirectoryAvailability(){
        assertThat(visibility.readOwner("self",null,"")).isEqualTo("self");
        assertThat(visibility.owners("self","")).containsExactly("self");verifyNoInteractions(directory);
        assertThatThrownBy(()->visibility.readOwner("self","other","")).isInstanceOf(ApiException.class);verifyNoInteractions(directory);
    }
    @Test void supervisorsAndHodsReadOnlyTheirCurrentExactDepartment(){
        when(directory.profile("self")).thenReturn(profile("self","Fixture Finance"));
        when(directory.profile("other")).thenReturn(profile("other","Fixture Finance"));
        for(String role:List.of("sup","supervisor","HOD","superadmin"))assertThat(visibility.readOwner("self","other",role)).isEqualTo("other");
        when(directory.profile("other")).thenReturn(profile("other","Fixture Operations"));
        assertThatThrownBy(()->visibility.readOwner("self","other","hod")).isInstanceOf(ApiException.class);
        when(directory.profile("self")).thenReturn(profile("self",""));
        assertThatThrownBy(()->visibility.readOwner("self","other","sup")).isInstanceOf(ApiException.class);
        assertThat(visibility.owners("self","hod")).containsExactly("self");
    }
    @Test void noRoleCanChangeAnotherPersonsPeriod(){
        for(String role:List.of("","sup","hod","superadmin")){
            assertThat(DelegationVisibility.own("self","self")).isEqualTo("self");
            assertThatThrownBy(()->DelegationVisibility.own("self","other")).isInstanceOf(ApiException.class);
            assertThat(DelegationVisibility.reviewer(role)).isEqualTo(List.of("sup","hod","superadmin").contains(role));
        }
    }
    @Test void directoryScopePrecedesPagingAndIsBoundToDepartment(){
        when(directory.profile("self")).thenReturn(profile("self","Fixture Finance"));
        when(directory.departmentUsers("Fixture Finance","Al","fixture-cursor")).thenReturn(new UserDirectory.ProfilePage(List.of(profile("other","Fixture Finance")),null));
        assertThat(visibility.users("self","hod","Al","fixture-cursor").items()).extracting(DirectoryProfile::id).containsExactly("other");
        when(directory.departmentUsers("Fixture Finance","",null)).thenReturn(new UserDirectory.ProfilePage(List.of(profile("other","Fixture Finance")),"next"));
        when(directory.departmentUsers("Fixture Finance","","next")).thenReturn(new UserDirectory.ProfilePage(List.of(profile("third","Fixture Finance")),null));
        assertThat(visibility.owners("self","sup")).containsExactlyInAnyOrder("self","other","third");
        when(directory.departmentUsers("Fixture Finance","","next")).thenReturn(new UserDirectory.ProfilePage(List.of(profile("foreign","Other")),null));
        assertThatThrownBy(()->visibility.owners("self","sup")).isInstanceOf(ApiException.class);
    }
    @Test void departmentListExcludesSelfWithoutRequiringAReviewerRole(){
        when(directory.profile("self")).thenReturn(profile("self","Fixture Finance"));
        when(directory.departmentUsers("Fixture Finance","",null)).thenReturn(new UserDirectory.ProfilePage(List.of(profile("self","Fixture Finance"),profile("other","Fixture Finance")),null));
        assertThat(visibility.departmentOwners("self")).containsExactly("other");
        verify(directory,times(1)).profile("self");
        assertThat(visibility.owners("self","")).containsExactly("self");
        assertThatThrownBy(()->visibility.readOwner("self","other","")).isInstanceOf(ApiException.class);
        assertThatThrownBy(()->visibility.users("self","","",null)).isInstanceOf(ApiException.class);
    }
    @Test void departmentListRejectsMissingUnverifiedOrChangedDepartmentAndDirectoryFailures(){
        when(directory.profile("self")).thenReturn(profile("self",""));
        assertThatThrownBy(()->visibility.departmentOwners("self")).isInstanceOf(ApiException.class);
        when(directory.profile("self")).thenReturn(profile("different-user","Fixture Finance"));
        assertThatThrownBy(()->visibility.departmentOwners("self")).isInstanceOf(ApiException.class);
        when(directory.profile("self")).thenReturn(profile("self","Fixture Finance"));
        when(directory.departmentUsers("Fixture Finance","",null)).thenReturn(new UserDirectory.ProfilePage(List.of(profile("foreign","Other")),null));
        assertThatThrownBy(()->visibility.departmentOwners("self")).isInstanceOf(ApiException.class);
        when(directory.profile("self")).thenThrow(new ApiException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,"DIRECTORY_UNAVAILABLE","Fixture directory unavailable"));
        assertThatThrownBy(()->visibility.departmentOwners("self")).isInstanceOf(ApiException.class);
    }
}
