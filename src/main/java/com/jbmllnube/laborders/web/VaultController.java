package com.jbmllnube.laborders.web;

import io.swagger.v3.oas.annotations.Operation;
import com.jbmllnube.laborders.vault.Enrolled;
import com.jbmllnube.laborders.vault.SecretInfo;
import com.jbmllnube.laborders.vault.SecretKind;
import com.jbmllnube.laborders.vault.SecretNotFoundException;
import com.jbmllnube.laborders.vault.TransactionalProfile;
import com.jbmllnube.laborders.vault.Vault;
import com.jbmllnube.laborders.vault.VaultOverview;
import java.io.IOException;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * The signed-in doctor's credential vault. Sealing and listing only: opening a secret is a domain call made by
 * signing, never an endpoint. Nothing secret is logged or returned.
 */
@RestController
@RequestMapping("/api/me/vault")
@Profile("!receiver")
class VaultController {

  private static final Logger LOG = LoggerFactory.getLogger(VaultController.class);

  private final Vault vault;
  private final BearerAuth auth;

  VaultController(Vault vault, BearerAuth auth) {
    this.vault = vault;
    this.auth = auth;
  }

  record ProfileRequest(String identificationNumber, String fingerCode, String email, String cellphoneNumber,
      String city, String address, String passphrase) {}

  @GetMapping
  @Operation(summary = "What is sealed in the vault", description = "Kinds, clear metadata and lock state; never a secret.")
  VaultOverview overview(@RequestHeader(value = "Authorization", required = false) String authorization) {
    return vault.overview(doctorId(authorization));
  }

  @Operation(summary = "Enrol the own certificate", description = "Multipart: the .p12 file, its password and a new vault passphrase. Sealed with a key derived from the passphrase; 201 on first enrolment, 200 when replaced.")
  @PutMapping(path = "/own-certificate", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  ResponseEntity<SecretInfo> putOwnCertificate(
      @RequestHeader(value = "Authorization", required = false) String authorization,
      @RequestParam(value = "file", required = false) MultipartFile file,
      @RequestParam(value = "password", required = false) String password,
      @RequestParam(value = "passphrase", required = false) String passphrase) throws IOException {
    UUID doctorId = doctorId(authorization);
    return respond(vault.enrollOwnCertificate(doctorId, file == null ? null : file.getBytes(), password, passphrase));
  }

  @Operation(summary = "Enrol the transactional signature profile", description = "The data of a transactional signature request, sealed under a vault passphrase; only masked metadata is shown back.")
  @PutMapping(path = "/transactional-profile", consumes = MediaType.APPLICATION_JSON_VALUE)
  ResponseEntity<SecretInfo> putTransactionalProfile(
      @RequestHeader(value = "Authorization", required = false) String authorization,
      @RequestBody ProfileRequest request) {
    UUID doctorId = doctorId(authorization);
    TransactionalProfile profile = new TransactionalProfile(request.identificationNumber(), request.fingerCode(),
        request.email(), request.cellphoneNumber(), request.city(), request.address());
    return respond(vault.enrollTransactionalProfile(doctorId, profile, request.passphrase()));
  }

  @DeleteMapping("/{kind}")
  @Operation(summary = "Remove a sealed secret", description = "kind is own-certificate or transactional-profile.")
  ResponseEntity<Void> delete(@RequestHeader(value = "Authorization", required = false) String authorization,
      @PathVariable("kind") String kind) {
    UUID doctorId = doctorId(authorization);
    vault.delete(doctorId, SecretKind.fromSlug(kind).orElseThrow(SecretNotFoundException::new));
    LOG.info("vault entry removed: doctor={} kind={}", doctorId, kind);
    return ResponseEntity.noContent().build();
  }

  private UUID doctorId(String authorization) {
    return auth.authenticate(authorization).doctor().id();
  }

  private static ResponseEntity<SecretInfo> respond(Enrolled enrolled) {
    return ResponseEntity.status(enrolled.replaced() ? HttpStatus.OK : HttpStatus.CREATED).body(enrolled.info());
  }
}
