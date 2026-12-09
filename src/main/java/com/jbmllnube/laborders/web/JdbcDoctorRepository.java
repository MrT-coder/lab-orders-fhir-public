package com.jbmllnube.laborders.web;

import com.jbmllnube.laborders.account.Doctor;
import com.jbmllnube.laborders.account.DoctorRepository;
import com.jbmllnube.laborders.account.DuplicateEmailException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;

class JdbcDoctorRepository implements DoctorRepository {

  private final JdbcClient jdbc;

  JdbcDoctorRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public Doctor insert(String fullName, String email, String passwordHash, Instant now) {
    UUID id = UUID.randomUUID();
    try {
      jdbc.sql("INSERT INTO doctors (id, full_name, email, password_hash, created_at) VALUES (?, ?, ?, ?, ?)")
          .params(id, fullName, email, passwordHash, OffsetDateTime.ofInstant(now, java.time.ZoneOffset.UTC)).update();
    } catch (DuplicateKeyException e) {
      throw new DuplicateEmailException();
    }
    return new Doctor(id, fullName, email, now);
  }

  @Override
  public Optional<StoredDoctor> findByEmail(String email) {
    return jdbc.sql("SELECT id, full_name, email, password_hash, created_at FROM doctors WHERE email = ?").param(email)
        .query(JdbcDoctorRepository::stored).optional();
  }

  static Doctor doctor(ResultSet rs) throws SQLException {
    return new Doctor(rs.getObject("id", UUID.class), rs.getString("full_name"), rs.getString("email"),
        rs.getObject("created_at", OffsetDateTime.class).toInstant());
  }

  private static StoredDoctor stored(ResultSet rs, int row) throws SQLException {
    return new StoredDoctor(doctor(rs), rs.getString("password_hash"));
  }
}
