package com.uobkh.workflowplatform.directory;

import java.util.List;

/** Shared directory contract for authoring and runtime; it does not authenticate users. */
public interface UserDirectory {
    DirectoryPage search(String search, int page, int size);
    default DirectoryPage search(String search, int page, int size, String cursor) {
        return search(search, page, size);
    }
    DirectoryUser requireAvailable(String id);
    default DirectoryProfile profile(String id) { throw new com.uobkh.workflowplatform.common.api.ApiException(
            org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE, "DIRECTORY_PROFILE_UNAVAILABLE", "Entra organisational information is not configured"); }
    default List<DirectoryGroup> groups(String userId) { throw new com.uobkh.workflowplatform.common.api.ApiException(
            org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE, "DIRECTORY_GROUPS_UNAVAILABLE", "Entra membership is not configured"); }
    default ProfilePage candidates(DirectoryProfile owner, String groupId, String search, String cursor) {
        throw new com.uobkh.workflowplatform.common.api.ApiException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,
                "DIRECTORY_PROFILE_UNAVAILABLE", "Entra organisational information is not configured");
    }
    default ProfilePage candidates(DirectoryProfile owner,String groupId,String search,String cursor,boolean sameDepartment){
        if(sameDepartment)return candidates(owner,groupId,search,cursor);
        throw new com.uobkh.workflowplatform.common.api.ApiException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,
                "DIRECTORY_PROFILE_UNAVAILABLE","Cross-department directory selection is unavailable");
    }
    record ProfilePage(List<DirectoryProfile> items, String nextCursor) { }
    default ProfilePage departmentUsers(String department, String search, String cursor) {
        throw new com.uobkh.workflowplatform.common.api.ApiException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,
                "DIRECTORY_PROFILE_UNAVAILABLE", "Department directory search is unavailable");
    }
    default List<DirectoryUser> groupMembers(String id) {
        throw new com.uobkh.workflowplatform.common.api.ApiException(
                org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,
                "DIRECTORY_GROUPS_UNAVAILABLE", "Candidate group membership is not configured");
    }

    record DirectoryPage(String provider, List<DirectoryUser> items, int page, int size, long totalElements, String nextCursor) {
        public DirectoryPage(String provider, List<DirectoryUser> items, int page, int size, long totalElements) {
            this(provider, items, page, size, totalElements, null);
        }
    }
}
