package com.jbmllnube.laborders.web;

import com.jbmllnube.laborders.mapping.CatalogTest;
import com.jbmllnube.laborders.mapping.LocalTestCode;
import com.jbmllnube.laborders.mapping.LoincMapping;
import com.jbmllnube.laborders.mapping.ReviewStatus;
import com.jbmllnube.laborders.mapping.TestCatalog;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;

/** The test menu and its LOINC mappings, read from the {@code catalog_tests} table. */
class JdbcTestCatalog implements TestCatalog {

  private static final String COLUMNS = "local_system, local_code, name, loinc_code, loinc_display, review_status";

  private final JdbcClient jdbc;

  JdbcTestCatalog(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public Optional<LoincMapping> find(LocalTestCode code) {
    return jdbc.sql("SELECT " + COLUMNS + " FROM catalog_tests WHERE local_system = ? AND local_code = ?")
        .params(code.system(), code.code()).query((rs, n) -> test(rs)).optional()
        .map(CatalogTest::mapping);
  }

  @Override
  public List<CatalogTest> tests() {
    return jdbc.sql("SELECT " + COLUMNS + " FROM catalog_tests ORDER BY position").query((rs, n) -> test(rs)).list();
  }

  private static CatalogTest test(ResultSet rs) throws SQLException {
    LocalTestCode local = new LocalTestCode(rs.getString("local_system"), rs.getString("local_code"));
    String loinc = rs.getString("loinc_code");
    LoincMapping mapping = loinc == null ? null : new LoincMapping(local, loinc, rs.getString("loinc_display"),
        ReviewStatus.valueOf(rs.getString("review_status")));
    return new CatalogTest(local, rs.getString("name"), mapping);
  }
}
