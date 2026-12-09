package com.jbmllnube.laborders.web;

import io.swagger.v3.oas.annotations.Operation;
import com.jbmllnube.laborders.issuing.Orders;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Which signing routes this server offers, so a client shows only the ones that can work. */
@RestController
@RequestMapping("/api/signing-methods")
@Profile("!receiver")
class SigningMethodsController {

  private final Orders orders;
  private final BearerAuth auth;

  SigningMethodsController(Orders orders, BearerAuth auth) {
    this.orders = orders;
    this.auth = auth;
  }

  record Methods(boolean ownCertificate, boolean transactional) {}

  @GetMapping
  @Operation(summary = "Signing routes this server offers",
      description = "transactional is false when the transactional signature provider is not configured.")
  Methods methods(@RequestHeader(value = "Authorization", required = false) String authorization) {
    auth.authenticate(authorization);
    return new Methods(true, orders.transactionalAvailable());
  }
}
