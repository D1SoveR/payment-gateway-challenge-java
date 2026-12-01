package com.checkout.payment.gateway.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

@Tag("Unit")
class SchemaInitialisationTest {

  @TempDir
  Path tempDir;

  @Test
  void schemaCanBeAppliedTwiceAndPreservesRows() throws Exception {
    String url = "jdbc:sqlite:" + tempDir.resolve("schema-test.db");
    try (Connection connection = DriverManager.getConnection(url)) {
      executeSchema(connection);
      insertPayment(connection);

      executeSchema(connection);

      try (Statement statement = connection.createStatement();
          ResultSet resultSet = statement.executeQuery("SELECT COUNT(*) FROM payments")) {
        assertThat(resultSet.next()).isTrue();
        assertThat(resultSet.getInt(1)).isEqualTo(1);
      }
    }
  }

  @Test
  void schemaContainsNoCardDataColumns() throws Exception {
    String url = "jdbc:sqlite:" + tempDir.resolve("columns-test.db");
    try (Connection connection = DriverManager.getConnection(url)) {
      executeSchema(connection);

      List<String> columns = new ArrayList<>();
      try (Statement statement = connection.createStatement();
          ResultSet resultSet = statement.executeQuery("PRAGMA table_info(payments)")) {
        while (resultSet.next()) {
          columns.add(resultSet.getString("name"));
        }
      }

      assertThat(columns)
          .doesNotContain("card_number", "cvv", "authorization_code", "pan");
    }
  }

  @Test
  void paymentIdIsStoredAsBlob() throws Exception {
    String url = "jdbc:sqlite:" + tempDir.resolve("blob-test.db");
    try (Connection connection = DriverManager.getConnection(url)) {
      executeSchema(connection);

      try (Statement statement = connection.createStatement();
          ResultSet resultSet = statement.executeQuery("PRAGMA table_info(payments)")) {
        String paymentIdType = null;
        while (resultSet.next()) {
          if ("payment_id".equals(resultSet.getString("name"))) {
            paymentIdType = resultSet.getString("type");
          }
        }
        assertThat(paymentIdType).isEqualToIgnoringCase("BLOB");
      }
    }
  }

  private void executeSchema(Connection connection) throws Exception {
    String schema;
    try (InputStream stream = getClass().getResourceAsStream("/schema.sql")) {
      assertThat(stream).as("schema.sql on the classpath").isNotNull();
      schema = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
    }

    for (String statementText : schema.split(";")) {
      if (statementText.isBlank()) {
        continue;
      }
      try (Statement statement = connection.createStatement()) {
        statement.execute(statementText);
      }
    }
  }

  private void insertPayment(Connection connection) throws Exception {
    String sql = "INSERT INTO payments (payment_id, idempotency_key, request_hash, requested_at, "
        + "status, card_suffix, expiry_month, expiry_year, currency, amount) "
        + "VALUES (?, ?, ?, ?, NULL, ?, ?, ?, ?, ?)";
    try (PreparedStatement statement = connection.prepareStatement(sql)) {
      statement.setBytes(1, new byte[16]);
      statement.setString(2, "schema-test-key");
      statement.setString(3, "0".repeat(64));
      statement.setString(4, "2026-12-01T10:00:00Z");
      statement.setString(5, "1234");
      statement.setInt(6, 12);
      statement.setInt(7, 2027);
      statement.setString(8, "GBP");
      statement.setInt(9, 100);
      statement.executeUpdate();
    }
  }
}
