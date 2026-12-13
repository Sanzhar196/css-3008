package org.narxoz.config;

import org.flywaydb.core.Flyway;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;

import java.sql.SQLException;

final class PostTrackDatabaseMigration {
    private PostTrackDatabaseMigration() {}

    static void run() {
        var flyway = Flyway.configure()
                .dataSource(System.getenv("POSTTRACK_DB_URL"), "posttrack_migrator",
                        System.getenv("POSTTRACK_MIGRATION_DB_PASSWORD"))
                .defaultSchema("public")
                .locations("classpath:db/migration")
                .load();
        flyway.migrate();
        try (var connection = flyway.getConfiguration().getDataSource().getConnection()) {
            connection.setSchema("public");
            connection.setAutoCommit(false);
            ScriptUtils.executeSqlScript(connection, new ClassPathResource("db/permissions/posttrack-runtime.sql"));
            connection.commit();
        } catch (SQLException ex) {
            throw new IllegalStateException("PostTrack runtime grants could not be applied", ex);
        }
    }
}
