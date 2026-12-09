package com.jbmllnube.laborders.web;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jbmllnube.laborders.vault.LockState;
import com.jbmllnube.laborders.vault.SealedSecret;
import com.jbmllnube.laborders.vault.SecretKind;
import com.jbmllnube.laborders.vault.VaultRepository;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;

class JdbcVaultRepository implements VaultRepository {

  private static final ObjectMapper JSON = new ObjectMapper();
  private static final TypeReference<Map<String, String>> STRING_MAP = new TypeReference<>() {};
  private static final String COLUMNS = "doctor_id, kind, salt, nonce, ciphertext, kdf_memory_kib, kdf_iterations, "
      + "kdf_parallelism, metadata, updated_at";

  private final JdbcClient jdbc;

  JdbcVaultRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public void save(SealedSecret s) {
    jdbc.sql("INSERT INTO vault_secrets (" + COLUMNS + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?) "
        + "ON CONFLICT (doctor_id, kind) DO UPDATE SET salt = EXCLUDED.salt, nonce = EXCLUDED.nonce, "
        + "ciphertext = EXCLUDED.ciphertext, kdf_memory_kib = EXCLUDED.kdf_memory_kib, "
        + "kdf_iterations = EXCLUDED.kdf_iterations, kdf_parallelism = EXCLUDED.kdf_parallelism, "
        + "metadata = EXCLUDED.metadata, updated_at = EXCLUDED.updated_at")
        .params(s.doctorId(), s.kind().name(), s.salt(), s.nonce(), s.ciphertext(), s.kdfMemoryKib(), s.kdfIterations(),
            s.kdfParallelism(), write(s.metadata()), OffsetDateTime.ofInstant(s.updatedAt(), ZoneOffset.UTC))
        .update();
  }

  @Override
  public Optional<SealedSecret> find(UUID doctorId, SecretKind kind) {
    return jdbc.sql("SELECT " + COLUMNS + " FROM vault_secrets WHERE doctor_id = ? AND kind = ?")
        .params(doctorId, kind.name()).query((rs, row) -> secret(rs)).optional();
  }

  @Override
  public List<SealedSecret> findAll(UUID doctorId) {
    return jdbc.sql("SELECT " + COLUMNS + " FROM vault_secrets WHERE doctor_id = ? ORDER BY kind").param(doctorId)
        .query((rs, row) -> secret(rs)).list();
  }

  @Override
  public boolean delete(UUID doctorId, SecretKind kind) {
    return jdbc.sql("DELETE FROM vault_secrets WHERE doctor_id = ? AND kind = ?").params(doctorId, kind.name())
        .update() > 0;
  }

  @Override
  public LockState lockState(UUID doctorId) {
    return jdbc.sql("SELECT failures, locked_until FROM vault_lock WHERE doctor_id = ?").param(doctorId)
        .query((rs, row) -> new LockState(rs.getInt("failures"), instant(rs, "locked_until"))).optional()
        .orElse(LockState.NONE);
  }

  @Override
  public LockState reserveAttempt(UUID doctorId, Instant now) {
    OffsetDateTime at = OffsetDateTime.ofInstant(now, ZoneOffset.UTC);
    // ON CONFLICT DO UPDATE locks the row, so concurrent attempts are counted one after another.
    return jdbc.sql("INSERT INTO vault_lock (doctor_id, failures) VALUES (?, 1) ON CONFLICT (doctor_id) DO UPDATE SET "
        + "failures = CASE WHEN vault_lock.locked_until <= ? THEN 1 ELSE vault_lock.failures + 1 END, "
        + "locked_until = CASE WHEN vault_lock.locked_until <= ? THEN NULL ELSE vault_lock.locked_until END "
        + "RETURNING failures, locked_until")
        .params(doctorId, at, at)
        .query((rs, n) -> new LockState(rs.getInt("failures"),
            rs.getObject("locked_until", OffsetDateTime.class) == null ? null
                : rs.getObject("locked_until", OffsetDateTime.class).toInstant()))
        .single();
  }

  @Override
  public void lock(UUID doctorId, Instant until) {
    jdbc.sql("UPDATE vault_lock SET locked_until = ? WHERE doctor_id = ?")
        .params(OffsetDateTime.ofInstant(until, ZoneOffset.UTC), doctorId).update();
  }

  @Override
  public void reset(UUID doctorId) {
    jdbc.sql("DELETE FROM vault_lock WHERE doctor_id = ?").param(doctorId).update();
  }

  private static SealedSecret secret(ResultSet rs) throws SQLException {
    return new SealedSecret(rs.getObject("doctor_id", UUID.class), SecretKind.valueOf(rs.getString("kind")),
        rs.getBytes("salt"), rs.getBytes("nonce"), rs.getBytes("ciphertext"), rs.getInt("kdf_memory_kib"),
        rs.getInt("kdf_iterations"), rs.getInt("kdf_parallelism"), read(rs.getString("metadata")),
        instant(rs, "updated_at"));
  }

  private static Instant instant(ResultSet rs, String column) throws SQLException {
    OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
    return value == null ? null : value.toInstant();
  }

  private static String write(Map<String, String> metadata) {
    try {
      return JSON.writeValueAsString(metadata);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException(e);
    }
  }

  private static Map<String, String> read(String json) {
    try {
      return JSON.readValue(json, STRING_MAP);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("Stored metadata is not valid JSON", e);
    }
  }
}
