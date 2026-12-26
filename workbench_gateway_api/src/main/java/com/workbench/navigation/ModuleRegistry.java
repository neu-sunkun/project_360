package com.workbench.navigation;

import com.workbench.shared.*;
import com.workbench.rbac.ModuleAccessStore;
import com.workbench.security.User;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import org.springframework.stereotype.Component;

@Component
public class ModuleRegistry {
  private static final Map<String,String> AUTHORING_MODULES = Map.of(
      "admin-workflows","workflow", "admin-decisions","decision",
      "admin-case-configuration","case-configuration", "admin-email-templates","email-template");
  private static final Set<String> AUTHORING_ROLES = Set.of("workflow-editor","workflow-publisher",
      "decision-editor","decision-publisher","case-configuration-editor","case-configuration-publisher",
      "email-template-editor","email-template-publisher");
  private static final Set<String> LEGACY = Set.of("sup","ta","fin","cus","tr","pwm");
  public static List<String> roleCodes(Object value) {
    return Json.array(value).stream().map(Json::text)
        .map(role->LEGACY.contains(role.toLowerCase(Locale.ROOT))?"superadmin":role).distinct().toList();
  }
  final Env env;
  private final ModuleAccessStore policies;
  private Snapshot snapshot;

  private record Snapshot(Path path, BasicFileAttributes file, Map<String,Object> registry) {
    boolean matches(Path currentPath, BasicFileAttributes currentFile) {
      return Objects.equals(path, currentPath) && (file == null ? currentFile == null
          : currentFile != null && file.lastModifiedTime().equals(currentFile.lastModifiedTime())
              && file.size() == currentFile.size() && Objects.equals(file.fileKey(), currentFile.fileKey()));
    }
  }

  public ModuleRegistry(Env env) {
    this(env,null);
  }
  @org.springframework.beans.factory.annotation.Autowired
  public ModuleRegistry(Env env,ModuleAccessStore policies){this.env=env;this.policies=policies;}

  private synchronized Map<String,Object> parsed() {
    try {
      String configuredPath = env.get("MODULES_CONFIG_PATH");
      Path path = configuredPath.isEmpty() ? null : Path.of(configuredPath);
      var file = path == null ? null : Files.readAttributes(path, BasicFileAttributes.class);
      if (snapshot != null && snapshot.matches(path, file)) return snapshot.registry();
      Map<String,Object> registry = Json.object(
          path == null
              ? Resources.json("config/modules.json")
              : Json.decode(Files.readString(path)));
      // Preserve mounted LAN URLs/layout while retiring legacy role codes there too.
      registry.remove("personas");
      var modules = new ArrayList<>(Json.objects(registry.get("modules")));
      if (modules.stream().noneMatch(module -> "daily-processing".equals(module.get("key")))) {
        Json.objects(Json.object(Resources.json("config/modules.json")).get("modules")).stream()
            .filter(module -> "daily-processing".equals(module.get("key")))
            .findFirst().ifPresent(module -> modules.add(new LinkedHashMap<>(module)));
      }
      registry.put("modules", modules);
      for(var module:modules) {
        if(ModuleAccessStore.protectedModule(Json.text(module.get("key")))) module.put("roles",List.of("admin","superadmin"));
        else if(AUTHORING_MODULES.containsKey(Json.text(module.get("key")))) {
          var roles=new ArrayList<>(roleCodes(module.get("roles")));
          roles.removeIf(AUTHORING_ROLES::contains);
          String prefix=AUTHORING_MODULES.get(Json.text(module.get("key")));
          roles.add(prefix+"-editor");roles.add(prefix+"-publisher");
          module.put("roles",roles);
        }
        else if(module.containsKey("roles")) module.put("roles",roleCodes(module.get("roles")));
      }
      snapshot = new Snapshot(path, file, registry);
      return snapshot.registry();
    } catch (Exception e) {
      throw new ApiException(503, "Module registry unavailable");
    }
  }

  public Map<String,Object> load() {
    return Json.object(copy(parsed()));
  }

  private static Object copy(Object value) {
    if (value instanceof Map<?,?>) {
      var result = new LinkedHashMap<String,Object>();
      Json.object(value).forEach((key, item) -> result.put(key, copy(item)));
      return result;
    }
    if (value instanceof List<?>) return new ArrayList<>(Json.array(value).stream().map(ModuleRegistry::copy).toList());
    return value;
  }

  public boolean allows(User user, Set<String> keys) {
    var configured = Json.objects(parsed().get("modules"));
    var overrides = policies == null ? Map.<String,Object>of() : policies.forUser(user);
    return configured.stream()
        .filter(module -> keys.contains(Json.text(module.get("key"))))
        .flatMap(module -> ModuleAccessStore.roles(module, overrides).stream())
        .anyMatch(user::has);
  }

  public List<Map<String, Object>> all() {
    return Json.objects(load().get("modules"));
  }
  public Map<String,Object> load(User user) {
    var registry=load();
    if(policies!=null) {
      var overrides=policies.forUser(user);
      for(var module:Json.objects(registry.get("modules")))module.put("roles",ModuleAccessStore.roles(module,overrides));
    }
    return registry;
  }
  public List<Map<String,Object>> all(User user){return Json.objects(load(user).get("modules"));}
}
