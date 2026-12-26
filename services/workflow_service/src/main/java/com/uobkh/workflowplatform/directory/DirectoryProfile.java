package com.uobkh.workflowplatform.directory;

/** Organisational data is never an authentication or approval-authority assertion. */
public record DirectoryProfile(String id, String name, String email, boolean enabled,
                               String country, String department, String userType) { }
