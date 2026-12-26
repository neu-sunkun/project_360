package com.workbench.mastersearch;

import com.workbench.security.User;
import com.workbench.shared.*;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/master-search")
public class SearchController {
  final SearchRepository search;
  final Preferences preferences;
  final EamRepository eam;

  public SearchController(SearchRepository search, Preferences preferences, EamRepository eam) {
    this.search = search;
    this.preferences = preferences;
    this.eam = eam;
  }

  @GetMapping("/eam")
  public Object scanEam(@RequestParam String accountNumber) {
    return eam.scan(accountNumber);
  }

  @GetMapping("/columns")
  public Object columns() {
    return search.columns();
  }

  @GetMapping("/source-status")
  public Object sourceStatus() {
    return search.sourceStatus();
  }

  @PostMapping
  public Object run(@RequestBody Map<String, Object> body, HttpServletRequest request) {
    Map<String, Object> spec = SearchRepository.definition(body);
    Map<String, Object> result = Json.object(search.search(body));
    try {
      result.put("totalCount", search.count(spec));
    } catch (Exception e) {
      result.put("totalCount", null);
    }
    try {
      preferences.record(User.from(request), spec, Json.array(result.get("items")).size());
      result.put("historySaved", true);
    } catch (Exception e) {
      result.put("historySaved", false);
    }
    return result;
  }

  @GetMapping("/favourites")
  public Object favourites(HttpServletRequest request) {
    return preferences.favourites(User.from(request));
  }

  @PostMapping("/favourites")
  public ResponseEntity<?> save(@RequestBody Map<String, Object> body, HttpServletRequest request) {
    return ResponseEntity.status(201).body(preferences.save(User.from(request), body));
  }

  @DeleteMapping("/favourites/{id}")
  public ResponseEntity<?> delete(@PathVariable String id, HttpServletRequest request) {
    if (!preferences.delete(User.from(request), id))
      throw new ApiException(404, "Favourite not found");
    return ResponseEntity.noContent().build();
  }

  @GetMapping("/history")
  public Object history(HttpServletRequest request) {
    return preferences.history(User.from(request));
  }

  @DeleteMapping("/history")
  public ResponseEntity<?> clear(HttpServletRequest request) {
    preferences.clear(User.from(request));
    return ResponseEntity.noContent().build();
  }
}
