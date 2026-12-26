package com.workbench.security;

import com.workbench.shared.*;
import io.lettuce.core.RedisClient;
import io.lettuce.core.api.StatefulRedisConnection;
import jakarta.annotation.PreDestroy;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

@Component
public class Sessions {
  private final Env env;
  private RedisClient client;
  private StatefulRedisConnection<String, String> connection;
  private final Map<String, Map<String, Object>> memory = new ConcurrentHashMap<>();
  private final Map<String,Long> boundIssued=new ConcurrentHashMap<>();

  public Sessions(Env env) {
    this.env = env;
  }

  public long idleMs() {
    return env.number("SESSION_IDLE_TIMEOUT_MIN", 30) * 60_000L;
  }

  public long absoluteMs() {
    return env.number("SESSION_ABSOLUTE_TIMEOUT_HOURS", 10) * 3600_000L;
  }

  synchronized StatefulRedisConnection<String, String> redis() {
    if (connection == null) {
      client = RedisClient.create(env.get("REDIS_URL"));
      connection = client.connect();
    }
    return connection;
  }

  boolean persistent() {
    return !env.get("REDIS_URL").isEmpty();
  }

  public Map<String, Object> read(String id) {
    if (id == null || id.isEmpty()) return null;
    if (persistent()) {
      String value = redis().sync().get("wb:session:" + id);
      return value == null ? null : Json.object(Json.decode(value));
    }
    return memory.get(id);
  }

  private void save(Map<String, Object> record) {
    String id = Json.text(record.get("sessionId"));
    long ttl = Math.max(1, number(record.get("absoluteExpiresAt")) - System.currentTimeMillis());
    if (persistent()) redis().sync().psetex("wb:session:" + id, ttl, Json.encode(record));
    else memory.put(id, record);
  }

  static long number(Object value) {
    return value instanceof Number n ? n.longValue() : 0L;
  }

  public boolean valid(Map<String, Object> session, User user) {
    return session != null
        && user.provider().equals(session.get("provider"))
        && (session.get("ownerKey") != null
            ? user.ownerKey().equals(session.get("ownerKey"))
            : user.sessionKey().equals(session.get("sub")))
        && number(session.get("absoluteExpiresAt")) > System.currentTimeMillis()
        && System.currentTimeMillis() - number(session.get("lastActivityAt")) <= idleMs();
  }

  public synchronized Map<String, Object> authenticate(
      User user, String requested, boolean stream) {
    if ("bypass".equals(user.provider()))
      return Json.map(
          "sessionId",
          "bypass",
          "sub",
          user.oid(),
          "provider",
          "bypass",
          "lastActivityAt",
          System.currentTimeMillis());
    Map<String, Object> session = read(requested);
    if (stream) {
      if (!valid(session, user)) throw new ApiException(401, "Active Workbench session required");
      return session;
    }
    if (requested != null && !requested.isBlank() && !valid(session, user))
      throw new ApiException(401, "Invalid, expired, or revoked session");
    if (session == null) {
      long now = System.currentTimeMillis();
      session =
          Json.map(
              "sessionId",
              UUID.randomUUID().toString(),
              "sub",
              user.sessionKey(),
              "ownerKey",
              user.ownerKey(),
              "provider",
              user.provider(),
              "name",
              user.name(),
              "username",
              user.username(),
              "roles",
              user.roles(),
              "createdAt",
              now,
              "lastActivityAt",
              now,
              "absoluteExpiresAt",
              now + absoluteMs());
      save(session);
      if (persistent())
        redis()
            .sync()
            .sadd("wb:session:user:" + user.sessionKey(), Json.text(session.get("sessionId")));
      List<Map<String, Object>> active = list(user.sessionKey());
      active.sort(Comparator.comparingLong(r -> number(r.get("createdAt"))));
      while (active.size() > env.number("SESSION_MAX_CONCURRENT", 5))
        revoke(Json.text(active.removeFirst().get("sessionId")));
    } else {
      session.put("roles", user.roles()); // Informational snapshot; never used as authority.
      session.put("lastActivityAt", System.currentTimeMillis());
      save(session);
    }
    return session;
  }

  public List<Map<String, Object>> list(String sub) {
    List<Map<String, Object>> rows = new ArrayList<>();
    if (persistent()) {
      for (String id : redis().sync().smembers("wb:session:user:" + sub)) {
        Map<String, Object> row = read(id);
        if (row != null) rows.add(row);
      }
    } else memory.values().stream().filter(r -> sub.equals(r.get("sub"))).forEach(rows::add);
    return rows;
  }

  /** An identity-service login owns one canonical session. Revocation/expiry cannot mint a replacement. */
  public synchronized Map<String,Object> authenticateBound(User user,String id,boolean stream) {
    if(!id.matches("[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}"))throw new ApiException(401,"Invalid identity session");
    Map<String,Object> session=read(id);
    if(stream) {if(!valid(session,user))throw new ApiException(401,"Active Workbench session required");return session;}
    if(session==null) {
      long now=System.currentTimeMillis();
      String index=user.provider()+":"+Json.text(user.claims().get("tid"))+":"+user.oid();
      var created=Json.map("sessionId",id,"sub",index,"ownerKey",user.ownerKey(),"provider",user.provider(),
        "name",user.name(),"username",user.username(),"roles",user.roles(),"createdAt",now,"lastActivityAt",now,"absoluteExpiresAt",now+absoluteMs());
      if(persistent()) {
        String value=redis().sync().eval("""
          local existing=redis.call('GET',KEYS[1]); if existing then return existing end
          if redis.call('EXISTS',KEYS[2])==1 then return '' end
          redis.call('SET',KEYS[1],ARGV[1],'PX',ARGV[2])
          redis.call('SET',KEYS[2],'1','PX',ARGV[3])
          redis.call('SADD',KEYS[3],ARGV[4]); return ARGV[1]
          """,io.lettuce.core.ScriptOutputType.VALUE,new String[]{"wb:session:"+id,"wb:session:bound-issued:"+id,"wb:session:user:"+index},
          Json.encode(created),String.valueOf(absoluteMs()),String.valueOf(absoluteMs()+86_400_000L),id);
        if(value==null||value.isEmpty())throw new ApiException(401,"Invalid, expired, or revoked session");
        session=Json.object(Json.decode(value));
      } else {
        boundIssued.entrySet().removeIf(entry->entry.getValue()<now);
        if(boundIssued.putIfAbsent(id,now+absoluteMs()+86_400_000L)!=null)throw new ApiException(401,"Invalid, expired, or revoked session");
        memory.put(id,created);session=created;
      }
      var active=list(index);active.sort(Comparator.comparingLong(row->number(row.get("createdAt"))));
      while(active.size()>env.number("SESSION_MAX_CONCURRENT",5))revoke(Json.text(active.removeFirst().get("sessionId")));
    }
    if(!valid(session,user))throw new ApiException(401,"Invalid, expired, or revoked session");
    session.put("roles",user.roles());session.put("lastActivityAt",System.currentTimeMillis());
    if(persistent()) {
      long ttl=number(session.get("absoluteExpiresAt"))-System.currentTimeMillis();
      if(ttl<=0 || redis().sync().set("wb:session:"+id,Json.encode(session),io.lettuce.core.SetArgs.Builder.xx().px(Math.max(1,ttl)))==null)
        throw new ApiException(401,"Invalid, expired, or revoked session");
    }else if(memory.replace(id,session)==null)throw new ApiException(401,"Invalid, expired, or revoked session");
    return session;
  }

  public void revoke(String id) {
    Map<String, Object> record = read(id);
    if (persistent()) {
      if (record != null) redis().sync().srem("wb:session:user:" + record.get("sub"), id);
      redis().sync().del("wb:session:" + id);
    } else memory.remove(id);
  }

  public int revokeAll(String sub) {
    List<Map<String, Object>> rows = list(sub);
    rows.forEach(r -> revoke(Json.text(r.get("sessionId"))));
    return rows.size();
  }

  @PreDestroy
  public void close() {
    if (connection != null) connection.close();
    if (client != null) client.shutdown();
  }
}
