package com.uobkh.workflowplatform.delegation;

import com.uobkh.workflowplatform.directory.*;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import static com.uobkh.workflowplatform.delegation.DelegationAuthorization.error;

/** Read-only department visibility is independent of eligibility to nominate cover. */
@Component
public class DelegationVisibility {
    private final UserDirectory directory;
    public DelegationVisibility(UserDirectory directory) { this.directory = directory; }
    public static boolean reviewer(String roles) {
        return roles != null && Arrays.stream(roles.split(",")).map(String::trim)
                .anyMatch(role -> Set.of("sup", "supervisor", "hod", "superadmin").contains(role.toLowerCase(Locale.ROOT)));
    }
    public static String own(String actor, String selected) {
        if (selected != null && !selected.isBlank() && !actor.equals(selected))
            throw error(HttpStatus.FORBIDDEN, "DELEGATION_OWNER_REQUIRED", "Only the owner may change an unavailable period");
        return actor;
    }
    public String readOwner(String actor, String selected, String roles) {
        String owner = selected == null || selected.isBlank() ? actor : selected;
        if (actor.equals(owner)) return owner;
        requireReviewer(roles);
        String department = department(actor);
        DirectoryProfile profile = directory.profile(owner);
        if (!owner.equals(profile.id()) || !department.equals(profile.department()))
            throw error(HttpStatus.FORBIDDEN, "DELEGATION_DEPARTMENT_REQUIRED", "Only unavailable periods in your own department may be viewed");
        return owner;
    }
    public UserDirectory.ProfilePage users(String actor, String roles, String search, String cursor) {
        requireReviewer(roles);
        return directory.departmentUsers(department(actor), search, cursor);
    }
    public Set<String> owners(String actor, String roles) {
        Set<String> owners = new HashSet<>(); owners.add(actor);
        if (!reviewer(roles)) return owners;
        DirectoryProfile profile = directory.profile(actor);
        if (!actor.equals(profile.id()) || profile.department() == null || profile.department().isBlank()) return owners;
        return collectDepartmentOwners(actor,profile.department());
    }
    private Set<String> collectDepartmentOwners(String actor,String department) {
        Set<String> owners = new HashSet<>(); owners.add(actor);
        String cursor = null; Set<String> seen = new HashSet<>();
        do {
            var page = directory.departmentUsers(department, "", cursor);
            if (page == null) throw error(HttpStatus.SERVICE_UNAVAILABLE, "DIRECTORY_UNAVAILABLE", "Department visibility could not be verified");
            for (var person : page.items()) {
                if (!department.equals(person.department()))
                    throw error(HttpStatus.SERVICE_UNAVAILABLE, "DIRECTORY_UNAVAILABLE", "Department visibility could not be verified");
                owners.add(person.id());
            }
            cursor = page.nextCursor();
            if (cursor != null && (!seen.add(cursor) || seen.size() > 100))
                throw error(HttpStatus.SERVICE_UNAVAILABLE, "DIRECTORY_UNAVAILABLE", "Department visibility could not be verified");
        } while (cursor != null);
        return owners;
    }
    /** All authenticated users may read colleague periods, but not their audit or management routes. */
    public Set<String> departmentOwners(String actor) {
        Set<String> result = collectDepartmentOwners(actor,department(actor));
        result.remove(actor);
        return result;
    }
    private String department(String actor) {
        var profile = directory.profile(actor);
        if (!actor.equals(profile.id()) || profile.department() == null || profile.department().isBlank())
            throw error(HttpStatus.FORBIDDEN, "DELEGATION_DEPARTMENT_REQUIRED", "A verified department is required to view other users' unavailable periods");
        return profile.department();
    }
    private static void requireReviewer(String roles) {
        if (!reviewer(roles)) throw error(HttpStatus.FORBIDDEN, "DELEGATION_FORBIDDEN", "Supervisor, HOD or superadmin access is required");
    }
}
