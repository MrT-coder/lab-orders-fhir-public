package com.jbmllnube.laborders.web;

import com.jbmllnube.laborders.shl.ShlAccess;
import com.jbmllnube.laborders.shl.ShlAccessLog;
import com.jbmllnube.laborders.shl.ShlFileStore;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Clock;
import java.util.Optional;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Serves SHL files for links with the {@code U} flag: {@code GET <url>?recipient=...} returns the JWE
 * itself (SHL spec). The link is a bearer token (D7): no authentication, no one-time use, no expiry
 * enforcement; every attempt is logged here, and {@link RejectedShlRequestLog} logs those that never get here.
 */
@RestController
@Profile("!receiver")
class ShlController {

  private static final MediaType JOSE = MediaType.parseMediaType("application/jose");

  private final ShlFileStore store;
  private final ShlAccessLog log;
  private final Clock clock;

  ShlController(ShlFileStore store, ShlAccessLog log, Clock clock) {
    this.store = store;
    this.log = log;
    this.clock = clock;
  }

  @GetMapping("/shl/{id}")
  ResponseEntity<String> file(@PathVariable("id") String id,
      @RequestParam(name = "recipient", required = false) String recipient, HttpServletRequest request) {
    request.setAttribute(RejectedShlRequestLog.HANDLED, Boolean.TRUE);
    if (!ShlIds.isValid(id)) {
      return answer(id, recipient, ResponseEntity.notFound().build());
    }
    if (recipient == null || recipient.isBlank()) {
      return answer(id, recipient, ResponseEntity.badRequest().build());
    }
    Optional<String> jwe = store.get(id);
    if (jwe.isEmpty()) {
      return answer(id, recipient, ResponseEntity.notFound().build());
    }
    return answer(id, recipient,
        ResponseEntity.ok().contentType(JOSE).cacheControl(CacheControl.noStore()).body(jwe.get()));
  }

  private ResponseEntity<String> answer(String id, String recipient, ResponseEntity<String> response) {
    log.record(new ShlAccess(clock.instant(), id, recipient, response.getStatusCode().value()));
    return response;
  }
}
