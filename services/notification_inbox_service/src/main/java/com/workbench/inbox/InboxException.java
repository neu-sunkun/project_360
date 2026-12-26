package com.workbench.inbox;

public class InboxException extends RuntimeException {
  final int status;
  public InboxException(int status, String message) { super(message); this.status = status; }
  static InboxException bad(String message) { return new InboxException(400, message); }
}
