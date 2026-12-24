package com.iam.common.tenancy;

import jakarta.persistence.EntityManagerFactory;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.UUID;
import org.springframework.jdbc.datasource.ConnectionHolder;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.stereotype.Component;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.interceptor.TransactionAttribute;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Tells PostgreSQL which tenant each transaction belongs to. The settings are transaction-local, so a pooled
 * connection never carries one tenant's scope into another's request.
 */
@Component("transactionManager")
public class TenantAwareTransactionManager extends JpaTransactionManager {

    private static final String APPLY_SCOPE = "SELECT set_config('app.organization_id', ?, true),"
            + " set_config('app.user_id', ?, true), set_config('app.system', ?, true)";

    public TenantAwareTransactionManager(EntityManagerFactory entityManagerFactory) {
        super(entityManagerFactory);
    }

    @Override
    protected void doBegin(Object transaction, TransactionDefinition definition) {
        super.doBegin(transaction, definition);
        try {
            applyScope(definition);
        } catch (SQLException | RuntimeException ex) {
            doCleanupAfterCompletion(transaction);
            throw new CannotCreateTransactionException("Could not apply the tenant scope", ex);
        }
    }

    private void applyScope(TransactionDefinition definition) throws SQLException {
        ConnectionHolder holder = (ConnectionHolder) TransactionSynchronizationManager.getResource(getDataSource());
        if (holder == null) {
            throw new IllegalStateException("No JDBC connection is bound to the transaction");
        }
        boolean system = definition instanceof TransactionAttribute attribute
                && attribute.getLabels().contains(SystemTransactional.LABEL);
        TenantScope scope = TenantScope.current();
        Connection connection = holder.getConnection();
        try (PreparedStatement statement = connection.prepareStatement(APPLY_SCOPE)) {
            statement.setString(1, text(scope.organizationId()));
            statement.setString(2, text(scope.userId()));
            statement.setString(3, system ? "on" : "off");
            statement.execute();
        }
    }

    private static String text(UUID id) {
        return id == null ? "" : id.toString();
    }
}
