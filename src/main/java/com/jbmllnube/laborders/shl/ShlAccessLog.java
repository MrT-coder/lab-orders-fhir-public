package com.jbmllnube.laborders.shl;

import java.util.List;

/** Audit log of link accesses (D7): the link is a bearer token, so every access is recorded. */
public interface ShlAccessLog {

  void record(ShlAccess access);

  List<ShlAccess> all();
}
