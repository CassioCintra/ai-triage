package io.github.cassiocintra.ai_triage.config;

import com.zaxxer.hikari.HikariDataSource;
import org.flywaydb.core.Flyway;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;

import javax.sql.DataSource;

@Configuration
public class HistoryConfig {

    private static final int CONNECTION_TIMEOUT_MILLIS = 3_000;
    private static final int QUERY_TIMEOUT_SECONDS = 10;

    @Bean
    public HikariDataSource historyDataSource(@Value("${triage.history.url}") String url,
                                              @Value("${triage.history.username}") String username,
                                              @Value("${triage.history.password}") String password) {
        var dataSource = new HikariDataSource();
        dataSource.setJdbcUrl(url);
        dataSource.setUsername(username);
        dataSource.setPassword(password);
        dataSource.setMaximumPoolSize(2);
        dataSource.setMinimumIdle(0);
        dataSource.setConnectionTimeout(CONNECTION_TIMEOUT_MILLIS);
        dataSource.addDataSourceProperty("socketTimeout", String.valueOf(QUERY_TIMEOUT_SECONDS));
        return dataSource;
    }

    @Bean
    public JdbcClient historyClient(DataSource historyDataSource) {
        return JdbcClient.create(historyDataSource);
    }

    @Bean
    public Flyway historyMigrations(DataSource historyDataSource) {
        return Flyway.configure().dataSource(historyDataSource).load();
    }
}
