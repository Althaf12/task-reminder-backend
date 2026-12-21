package com.eternivity.taskreminder;

import ch.vorburger.exec.ManagedProcessException;
import ch.vorburger.mariadb4j.DB;
import ch.vorburger.mariadb4j.DBConfigurationBuilder;

/** A throwaway MariaDB (10.11, as in production). Flyway creates the tables. */
public final class TestDatabase {

    private TestDatabase() {}

    public static String start() {
        try {
            DB db = DB.newEmbeddedDB(DBConfigurationBuilder.newBuilder().setPort(0).build());
            db.start();
            db.createDB("task_test");
            return "jdbc:mysql://localhost:" + db.getConfiguration().getPort()
                    + "/task_test?useSSL=false&allowPublicKeyRetrieval=true";
        } catch (ManagedProcessException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
