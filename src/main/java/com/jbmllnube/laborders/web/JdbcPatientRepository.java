package com.jbmllnube.laborders.web;

import com.jbmllnube.laborders.patient.ClinicPatient;
import com.jbmllnube.laborders.patient.DuplicatePatientException;
import com.jbmllnube.laborders.patient.PatientRepository;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;

class JdbcPatientRepository implements PatientRepository {

  private static final String COLUMNS =
      "id, given_name, family_name, identifier_system, identifier_value, gender, birth_date, created_at";

  private final JdbcClient jdbc;

  JdbcPatientRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public void insert(UUID doctorId, ClinicPatient p) {
    try {
      jdbc.sql("INSERT INTO patients (id, doctor_id, given_name, family_name, identifier_system, identifier_value, "
          + "gender, birth_date, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)")
          .params(p.id(), doctorId, p.givenName(), p.familyName(), p.identifierSystem(), p.identifierValue(),
              p.gender(), p.birthDate(), OffsetDateTime.ofInstant(p.createdAt(), ZoneOffset.UTC))
          .update();
    } catch (DuplicateKeyException e) {
      throw new DuplicatePatientException();
    }
  }

  @Override
  public List<ClinicPatient> search(UUID doctorId, String text, int limit) {
    if (text.isEmpty()) {
      return jdbc.sql("SELECT " + COLUMNS + " FROM patients WHERE doctor_id = ? "
          + "ORDER BY family_name, given_name, created_at LIMIT ?").params(doctorId, limit)
          .query((rs, n) -> patient(rs)).list();
    }
    String like = "%" + text.toLowerCase(java.util.Locale.ROOT).replace("\\", "\\\\").replace("%", "\\%")
        .replace("_", "\\_") + "%";
    return jdbc.sql("SELECT " + COLUMNS + " FROM patients WHERE doctor_id = ? AND ("
        + "lower(given_name || ' ' || family_name) LIKE ? OR lower(family_name || ' ' || given_name) LIKE ? "
        + "OR lower(identifier_value) LIKE ?) ORDER BY family_name, given_name, created_at LIMIT ?")
        .params(doctorId, like, like, like, limit).query((rs, n) -> patient(rs)).list();
  }

  @Override
  public Optional<ClinicPatient> find(UUID doctorId, UUID id) {
    return jdbc.sql("SELECT " + COLUMNS + " FROM patients WHERE doctor_id = ? AND id = ?").params(doctorId, id)
        .query((rs, n) -> patient(rs)).optional();
  }

  private static ClinicPatient patient(ResultSet rs) throws SQLException {
    return new ClinicPatient(rs.getObject("id", UUID.class), rs.getString("given_name"), rs.getString("family_name"),
        rs.getString("identifier_system"), rs.getString("identifier_value"), rs.getString("gender"),
        rs.getObject("birth_date", java.time.LocalDate.class),
        rs.getObject("created_at", OffsetDateTime.class).toInstant());
  }
}
