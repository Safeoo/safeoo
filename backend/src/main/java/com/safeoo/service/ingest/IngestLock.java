package com.safeoo.service.ingest;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.concurrent.Callable;

import javax.sql.DataSource;

import org.springframework.stereotype.Component;

/**
 * 거래 적재가 한 번에 하나만 돌게 한다 (F02-08, ⑫). PostgreSQL advisory lock을 쓴다.
 *
 * <p>실행 이력의 "실행 중" 상태로 판단하지 않는 이유: 앱이 강제 종료되면 그 상태가 남아 적재가 영영 막힌다.
 * advisory lock은 잡은 DB 연결이 끊기면 풀리고, 앱을 둘 띄워도 함께 지켜진다. 적재가 도는 동안 연결 하나를 쓴다.
 */
@Component
class IngestLock {

    /** 이 DB에서 거래 적재를 뜻하는 잠금 번호. 다른 잠금을 만들 때는 다른 번호를 쓴다 */
    static final long KEY = 5_200_012L;

    private final DataSource dataSource;

    IngestLock(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    <T> T runExclusively(Callable<T> work) throws Exception {
        try (Connection connection = dataSource.getConnection()) {
            if (!call(connection, "SELECT pg_try_advisory_lock(" + KEY + ")")) {
                throw new IngestAlreadyRunningException();
            }
            try {
                return work.call();
            } finally {
                // 연결은 풀로 돌아갈 뿐 끊기지 않으므로 직접 푼다
                call(connection, "SELECT pg_advisory_unlock(" + KEY + ")");
            }
        }
    }

    private static boolean call(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement(); ResultSet result = statement.executeQuery(sql)) {
            return result.next() && result.getBoolean(1);
        }
    }
}
