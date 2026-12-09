package com.jbmllnube.laborders.receiver;

import java.util.List;

/** What the lab sees after receiving a link: the Task written (or found), who signed, the tests, and warnings. */
public record Receipt(String taskId, boolean alreadyReceived, String signerSubject, List<String> tests,
    List<String> warnings) {

  public Receipt {
    tests = List.copyOf(tests);
    warnings = List.copyOf(warnings);
  }
}
