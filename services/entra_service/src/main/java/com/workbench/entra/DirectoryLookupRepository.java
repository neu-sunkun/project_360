package com.workbench.entra;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Read-only lookup of one synchronized directory user by email. The SQL lives in directory-lookup.sql. */
@Repository
public class DirectoryLookupRepository {
  static final String SQL=resource("/directory-lookup.sql");
  private final JdbcTemplate db;
  public DirectoryLookupRepository(JdbcTemplate db){this.db=db;}

  public record DirectoryUser(String entraObjectId,String name,String email,String userPrincipalName,String status,String reason) {}

  public Optional<DirectoryUser> lookup(String tenant,String email) {
    var rows=db.query(SQL,(row,index)->{
      // Most serious first: removal, then Entra's own disabled flag, then a Workbench suspension.
      String status="ACTIVE",reason=null;
      if(row.getBoolean("deleted")){status="DELETED";reason="Account was removed from the Entra directory";}
      else if(row.getObject("account_enabled")==null){status="DISABLED";reason="Account is not reported as enabled in Entra";}
      else if(!row.getBoolean("account_enabled")){status="DISABLED";reason="Account is disabled in Entra";}
      else if(row.getBoolean("is_suspended")){status="SUSPENDED";reason=row.getString("suspension_reason");}
      return new DirectoryUser(row.getString("entra_object_id"),row.getString("display_name"),
        row.getString("mail"),row.getString("user_principal_name"),status,reason);
    },tenant,email,email);
    if(rows.stream().filter(user->!"DELETED".equals(user.status())).count()>1)throw new Settings.Failure(409,"AMBIGUOUS_EMAIL");
    return rows.stream().findFirst();
  }

  private static String resource(String path) {
    try(InputStream input=DirectoryLookupRepository.class.getResourceAsStream(path)) {
      return new String(Objects.requireNonNull(input,path).readAllBytes(),StandardCharsets.UTF_8);
    } catch(IOException failure){throw new UncheckedIOException(failure);}
  }
}
