package com.workbench.mastersearch;

import com.workbench.configuration.Database;
import com.workbench.security.User;
import com.workbench.shared.*;
import java.util.*;
import org.springframework.stereotype.Repository;

@Repository
public class Preferences {
  private final Database db;
  private volatile boolean ready;

  public Preferences(Database db) {
    this.db = db;
  }

  synchronized void ready() {
    if (ready) return;
    db.update(
        "mastersearch",
        "create table if not exists master_search_favourites (id uuid primary key, owner_key text"
            + " not null, name varchar(80) not null, definition jsonb not null, created_at"
            + " timestamptz not null default now(), updated_at timestamptz not null default"
            + " now())");
    db.update(
        "mastersearch",
        "create unique index if not exists master_search_favourites_owner_name on"
            + " master_search_favourites (owner_key, lower(name))");
    db.update(
        "mastersearch",
        "create table if not exists master_search_history (id uuid primary key, owner_key text not"
            + " null, definition jsonb not null, result_count integer not null, searched_at"
            + " timestamptz not null default now())");
    db.update(
        "mastersearch",
        "create index if not exists master_search_history_owner_time on master_search_history"
            + " (owner_key, searched_at desc, id desc)");
    ready = true;
  }

  Map<String, Object> favourite(Map<String, Object> row) {
    return Json.map(
        "id",
        row.get("id"),
        "name",
        row.get("name"),
        "definition",
        row.get("definition"),
        "createdAt",
        row.get("created_at"),
        "updatedAt",
        row.get("updated_at"));
  }

  public Object favourites(User user) {
    ready();
    return db
        .query(
            "mastersearch",
            "select id, name, definition, created_at, updated_at from master_search_favourites"
                + " where owner_key = $1 order by lower(name), id",
            user.ownerKey())
        .stream()
        .map(this::favourite)
        .toList();
  }

  public Object save(User user, Map<String, Object> body) {
    ready();
    Object raw = body.get("name");
    String name = Json.text(raw).trim();
    if (!(raw instanceof String) || name.isEmpty() || name.length() > 80)
      throw ApiException.bad("Give the favourite a name of 1 to 80 characters");
    Map<String, Object> spec = SearchRepository.definition(Json.object(body.get("definition")));
    long count =
        ((Number)
                db.query(
                        "mastersearch",
                        "select count(*) as total from master_search_favourites where owner_key ="
                            + " $1",
                        user.ownerKey())
                    .getFirst()
                    .get("total"))
            .longValue();
    if (count >= 25) throw ApiException.bad("Maximum of 25 favourite searches reached");
    try {
      return favourite(
          db.query(
                  "mastersearch",
                  "insert into master_search_favourites (id,owner_key,name,definition) values"
                      + " ($1,$2,$3,$4::jsonb) returning id,name,definition,created_at,updated_at",
                  UUID.randomUUID().toString(),
                  user.ownerKey(),
                  name,
                  Json.encode(spec))
              .getFirst());
    } catch (Database.DatabaseFailure e) {
      if ("23505".equals(e.code))
        throw new ApiException(409, "You already have a favourite with this name");
      throw e;
    }
  }

  public boolean delete(User user, String id) {
    ready();
    if (!id.matches("[0-9a-fA-F-]{36}")) throw ApiException.bad("Invalid favourite ID");
    return db.update(
            "mastersearch",
            "delete from master_search_favourites where owner_key = $1 and id = $2",
            user.ownerKey(),
            id)
        > 0;
  }

  public Object history(User user) {
    ready();
    return db
        .query(
            "mastersearch",
            "select id,definition,result_count,searched_at from master_search_history where"
                + " owner_key = $1 order by searched_at desc,id desc limit 50",
            user.ownerKey())
        .stream()
        .map(
            r ->
                Json.map(
                    "id",
                    r.get("id"),
                    "definition",
                    r.get("definition"),
                    "resultCount",
                    r.get("result_count"),
                    "searchedAt",
                    r.get("searched_at")))
        .toList();
  }

  public void clear(User user) {
    ready();
    db.update(
        "mastersearch", "delete from master_search_history where owner_key = $1", user.ownerKey());
  }

  public void record(User user, Map<String, Object> spec, int count) {
    ready();
    db.transaction(
        "mastersearch",
        false,
        q -> {
          q.update(
              "insert into master_search_history (id,owner_key,definition,result_count) values"
                  + " ($1,$2,$3::jsonb,$4)",
              UUID.randomUUID().toString(),
              user.ownerKey(),
              Json.encode(spec),
              count);
          q.update(
              "delete from master_search_history where owner_key = $1 and id not in (select id from"
                  + " master_search_history where owner_key = $1 order by searched_at desc,id desc"
                  + " limit 50)",
              user.ownerKey());
          return null;
        });
  }
}
