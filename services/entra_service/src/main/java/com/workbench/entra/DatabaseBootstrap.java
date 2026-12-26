package com.workbench.entra;

import java.nio.file.*;
import java.sql.*;
import java.util.*;

/** Owner-only deployment job, run by the Helm hook before each install or upgrade. Never started by the serving application. */
final class DatabaseBootstrap {
  static void run(Map<String,String> env)throws Exception {
    String step="READ_OWNER_USERNAME";
    try {
    boolean iam="iam".equals(env.get("DATABASE_AUTH"));
    Path admin=Path.of(env.getOrDefault("ENTRA_BOOTSTRAP_ADMIN_DIRECTORY","/run/secrets/rds-admin"));
    String username=iam?env.get("ENTRA_SYNC_DB_USERNAME"):Files.exists(admin.resolve("username"))?read(admin.resolve("username")):read(admin.resolve("user"));
    step="READ_OWNER_PASSWORD";
    String password=iam?null:read(admin.resolve("password"));
    step="VALIDATE_CONFIGURATION";
    String url=Objects.requireNonNull(env.get("ENTRA_SYNC_JDBC_URL"));
    String tenant=UUID.fromString(env.get("ENTRA_GRAPH_TENANT_ID")).toString();
    // This environment's sync login (DATABASE_ROLE_PREFIX); a bad prefix stops here, before any change.
    String syncRole=DatabaseRoles.name(env,"workbench_entra_sync");
    step="READ_SYNC_PASSWORD";
    String syncPassword=iam?null:read(Path.of(env.get("ENTRA_SYNC_DB_PASSWORD_FILE")));
    if(!iam&&!syncPassword.matches("[a-f0-9]{64}"))throw new Prerequisite("SYNC_CREDENTIAL_FORMAT_INVALID");
    // Read every packaged migration before making any database changes.
    step="VERIFY_MIGRATION_FILES";
    Path migrations=Path.of(env.getOrDefault("ENTRA_BOOTSTRAP_SQL_DIRECTORY","/app/migrations"));
    var scripts=new LinkedHashMap<String,String>();
    for(String file:DatabaseContract.MIGRATIONS)scripts.put(file,DatabaseRoles.render(Files.readString(migrations.resolve(file)),env));
    step="CONNECT_OWNER";
    try(var pool = iam ? new com.zaxxer.hikari.HikariDataSource() : null) {
    if (iam) IamDatabase.configure(pool, env::get);
    try(Connection c=iam ? pool.getConnection() : DriverManager.getConnection(url,username,password)) {
      var sql=c.createStatement();sql.execute("SET statement_timeout='180s'; SET lock_timeout='10s'; SET TIME ZONE 'Asia/Singapore'");
      step="ACQUIRE_BOOTSTRAP_LOCK";
      sql.execute("SELECT pg_advisory_lock(hashtextextended('entra_access:deployment-bootstrap',0))");
      Exception primary=null;
      try {
        step="VERIFY_RBAC_SCHEMA";
        try(var row=sql.executeQuery("SELECT count(*) FROM information_schema.tables WHERE table_schema='rbac' AND table_type='BASE TABLE'")) {
          row.next();int count=row.getInt(1);if(count!=7)throw new Prerequisite("RBAC_TABLE_COUNT_MISMATCH",count);
        }
        step="VERIFY_BASE_CONTRACT";
        DatabaseContract.verifyBase(c,syncRole,iam);
        step="VERIFY_ACTIVE_TENANT";
        try(var check=c.prepareStatement("SELECT count(*) FROM rbac.sync_state WHERE tenant_id=?::uuid AND is_active")) {
          check.setString(1,tenant);try(var row=check.executeQuery()){row.next();if(row.getInt(1)!=1)throw new Prerequisite("ACTIVE_TENANT_MISSING");}
        }
        step="INSPECT_SYNC_LOGIN";
        boolean exists;
        try(var inspect=c.prepareStatement("SELECT rolsuper OR rolcreatedb OR rolcreaterole OR rolreplication OR rolbypassrls AS privileged, rolcanlogin, pg_has_role(current_user,oid,'MEMBER') AS member FROM pg_roles WHERE rolname=?")) {
          inspect.setString(1,syncRole);
          try(var row=inspect.executeQuery()){exists=row.next();if(iam && (!exists || row.getBoolean(2) || !row.getBoolean(3))) throw new Prerequisite("SYNC_ROLE_NOT_PROVISIONED");
            if(exists&&row.getBoolean(1))throw new Prerequisite("SYNC_LOGIN_IS_PRIVILEGED");}
        }
        if (!iam) {
          if(!exists) {
            step="CREATE_RESTRICTED_SYNC_LOGIN";
            sql.execute("CREATE ROLE \""+syncRole+"\" LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS PASSWORD '"+syncPassword+"'");
          }
          // Hardened databases may revoke PUBLIC CONNECT. A previous failed install can
          // leave the login created before 002 granted access. Repair only this intended
          // database privilege before testing its retained password; never reset it.
          step="VERIFY_SYNC_DATABASE_CONNECT";
          boolean canConnect;
          try(var connect=c.prepareStatement("SELECT has_database_privilege(?, current_database(), 'CONNECT')")) {
            connect.setString(1,syncRole);try(var row=connect.executeQuery()){row.next();canConnect=row.getBoolean(1);}
          }
          if(!canConnect) {
            step="GRANT_SYNC_DATABASE_CONNECT";
            String database=c.getCatalog().replace("\"","\"\"");
            sql.execute("GRANT CONNECT ON DATABASE \""+database+"\" TO \""+syncRole+"\"");
          }
          // An existing login must still match its retained Secret before other grants.
          if(exists) {
            step="AUTHENTICATE_EXISTING_SYNC_LOGIN";
            try(var ignored=DriverManager.getConnection(url,syncRole,syncPassword)){}
          }
        }
        step="APPLY_ACCESS_CACHE_MIGRATION";
        sql.execute(scripts.get("000_access_cache.sql"));
        step="APPLY_DIRECTORY_MIGRATION";
        sql.execute(scripts.get("001_directory_sync.sql"));
        step="APPLY_SYNC_PRIVILEGES";
        sql.execute(scripts.get("002_sync_privileges.sql"));
        step="VERIFY_INSTALLED_CONTRACT";
        DatabaseContract.verifyInstalled(c);
        step="AUTHENTICATE_SYNC_LOGIN";
        try(var sync=iam ? pool.getConnection() : DriverManager.getConnection(url,syncRole,syncPassword)) {
          if (iam) sync.createStatement().execute("SET ROLE \"" + syncRole + "\"");
          step="VERIFY_SYNC_READ_ACCESS";
          sync.createStatement().execute("SELECT users_delta_link,groups_delta_link,sync_requested_version FROM rbac.sync_state LIMIT 0");
        }
        System.out.println("Entra additive migrations and restricted sync role ready; seven tables and existing local policy retained.");
      } catch(Exception failure) {primary=failure;throw failure;}
      finally {
        // A failed explicit BEGIN in a migration can leave the connection aborted.
        // Roll it back before unlocking, and never hide the original failure with 25P02.
        try {
          if(primary!=null)sql.execute("ROLLBACK");
          else step="RELEASE_BOOTSTRAP_LOCK";
          sql.execute("SELECT pg_advisory_unlock(hashtextextended('entra_access:deployment-bootstrap',0))");
        }catch(Exception cleanup){if(primary!=null)primary.addSuppressed(cleanup);else throw cleanup;}
      }
    }
    }
    }catch(Exception failure){throw new Failure(step,failure);}
  }
  private static String read(Path file)throws Exception {String value=Files.readString(file).trim();if(value.isEmpty())throw new Prerequisite("EMPTY_BOOTSTRAP_CREDENTIAL");return value;}
  static final class Prerequisite extends Exception {
    final Integer observedTables;
    Prerequisite(String code){this(code,null);}
    Prerequisite(String code,Integer count){super(code);observedTables=count;}
  }
  static final class Failure extends Exception {
    final String step;
    Failure(String step,Exception cause){super("BOOTSTRAP_FAILED",cause);this.step=step;}
  }
  /** Only static codes/hints, SQLSTATE, counts and known contract identifiers enter the Job log. */
  static String diagnostic(Exception failure) {
    String step=failure instanceof Failure known?known.step:"UNKNOWN";
    String state="NONE",code="UNEXPECTED_BOOTSTRAP_ERROR",hint="Check the reported bootstrap step.";
    Integer tables=null;
    String contract="";
    for(Throwable cause=failure;cause!=null;cause=cause.getCause()) {
      if(cause instanceof DatabaseContract.Incomplete incomplete) {
        code="RBAC_CONTRACT_INCOMPLETE";contract=" issues=["+String.join(";",incomplete.issues)+"]";
        hint="All detected prerequisites are listed together. Bundled functions are installed by the Job; existing RBAC policy/schema must be complete and owner-accessible.";break;
      }
      if(cause instanceof SQLException sql && sql.getSQLState()!=null && sql.getSQLState().matches("[0-9A-Z]{5}")){state=sql.getSQLState();break;}
    }
    switch(state) {
      case "28P01","28000" -> {code="DATABASE_AUTHENTICATION_FAILED";hint=step.contains("SYNC")?"The retained sync Secret must match the existing database login; do not rotate it implicitly.":"Check IAM connectivity or local owner credentials.";}
      case "42501" -> {
        code="DATABASE_PERMISSION_DENIED";
        hint=step.startsWith("AUTHENTICATE_")&&step.contains("SYNC")
          ?"The sync login was denied database connection access; check its CONNECT privilege and database access policy."
          :step.equals("GRANT_SYNC_DATABASE_CONNECT")
          ?"The database owner must be able to grant CONNECT to workbench_entra_sync on the target database."
          :"The owner login needs the relevant existing RBAC object ownership/grants and permission to create the restricted sync login.";
      }
      case "3D000" -> {code="DATABASE_MISSING";hint="The cloud entra_access database must already exist.";}
      case "42P01","3F000","42883","42703" -> {code="RBAC_SCHEMA_PREREQUISITE_MISSING";hint="Check the existing seven-table RBAC schema and its freshness/cache prerequisite migrations.";}
      case "55P03","57014","40P01" -> {code="DATABASE_LOCK_OR_TIMEOUT";hint="Check concurrent database activity and connection/statement timeouts before retrying.";}
      default -> {if(!state.equals("NONE")){code="DATABASE_SQL_ERROR";hint="Use the reported step and SQLSTATE for database diagnosis; SQL and credential values are intentionally omitted.";}}
    }
    for(Throwable cause=failure;cause!=null;cause=cause.getCause()) {
      if(cause instanceof Prerequisite required) {
        code=required.getMessage();tables=required.observedTables;
        hint=switch(code){
          case "RBAC_TABLE_COUNT_MISMATCH" -> "Expected seven visible RBAC tables; check the target database, schema and owner visibility.";
          case "ACTIVE_TENANT_MISSING" -> "The configured tenant must already have an active sync_state row.";
          case "SYNC_ROLE_NOT_PROVISIONED" -> "Provision the NOLOGIN sync role and grant it to the IAM login.";
          case "SYNC_LOGIN_IS_PRIVILEGED" -> "The existing sync login must remain restricted.";
          default -> "Check the mounted bootstrap credential files; existing passwords were not reset.";
        };break;
      }
      if(cause instanceof javax.net.ssl.SSLException || cause instanceof java.security.cert.CertificateException) {code="DATABASE_TLS_FAILED";hint="Check the RDS CA bundle, database hostname and TLS trust.";break;}
      if(cause instanceof AccessDeniedException) {code="SECRET_FILE_ACCESS_DENIED";hint="Check Secret mount permissions for the Job UID/fsGroup.";break;}
      if(cause instanceof NoSuchFileException) {code="REQUIRED_FILE_MISSING";hint="Check the credential keys or migration files required by the reported step.";break;}
      if(cause instanceof java.net.UnknownHostException) {code="DATABASE_DNS_FAILED";hint="Check the discovered RDS endpoint and pod DNS resolution.";break;}
      if(cause instanceof java.net.ConnectException || cause instanceof java.net.SocketTimeoutException) {code="DATABASE_CONNECTION_FAILED";hint="Check RDS reachability, security groups and pod networking.";break;}
    }
    return "Entra database bootstrap failed: step="+step+" code="+code+" sqlstate="+state+(tables==null?"":" observed_tables="+tables+" expected_tables=7")+contract+". "+hint;
  }
}
