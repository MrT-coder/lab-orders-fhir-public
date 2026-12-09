package com.jbmllnube.laborders.web;

import com.jbmllnube.laborders.account.Doctor;
import com.jbmllnube.laborders.account.SessionRepository;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;

class JdbcSessionRepository implements SessionRepository {

  private final JdbcClient jdbc;

  JdbcSessionRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public void save(String tokenHash, UUID doctorId, Instant createdAt, Instant expiresAt) {
    jdbc.sql("INSERT INTO sessions (token_hash, doctor_id, created_at, expires_at) VALUES (?, ?, ?, ?)")
        .params(tokenHash, doctorId, OffsetDateTime.ofInstant(createdAt, ZoneOffset.UTC),
            OffsetDateTime.ofInstant(expiresAt, ZoneOffset.UTC)).update();
  }

  @Override
  public Optional<Doctor> findDoctor(String tokenHash, Instant now) {
    return jdbc.sql("SELECT d.id, d.full_name, d.email, d.created_at FROM sessions s JOIN doctors d ON d.id = s.doctor_id "
        + "WHERE s.token_hash = ? AND s.expires_at > ?").params(tokenHash, OffsetDateTime.ofInstant(now, ZoneOffset.UTC))
        .query((rs, row) -> JdbcDoctorRepository.doctor(rs)).optional();
  }

  @Override
  public void delete(String tokenHash) {
    jdbc.sql("DELETE FROM sessions WHERE token_hash = ?").param(tokenHash).update();
  }
}
