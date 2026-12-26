package com.workbench.inbox;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
@Component
public class Settings {
  final Environment environment;
  public Settings(Environment environment) { this.environment = environment; }
  public String get(String name) { return get(name, ""); }
  public String get(String name, String fallback) { return environment.getProperty(name, fallback).trim(); }
  public boolean flag(String name) { return "true".equalsIgnoreCase(get(name)); }
  public int number(String name, int fallback) { return Integer.parseInt(get(name, "" + fallback)); }
}
