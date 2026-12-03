package com.neuroforge.nexus.repository;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.neuroforge.nexus.domain.InitialAdminRegistration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@DataJpaTest(properties = {
        "spring.flyway.enabled=false",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.properties.hibernate.default_schema=PUBLIC",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.url=jdbc:h2:mem:admin-transfer-lock;MODE=PostgreSQL;DB_CLOSE_DELAY=-1"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class AdminTransferLockConcurrencyTest {
    @Autowired
    private InitialAdminRegistrationRepository registrations;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Test
    void serializesConcurrentAdministratorTransfersOnTheSingletonRow() throws Exception {
        InitialAdminRegistration registration = new InitialAdminRegistration();
        registration.id = 1L;
        registration.status = "COMPLETED";
        registrations.saveAndFlush(registration);

        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch firstLocked = new CountDownLatch(1);
        CountDownLatch releaseFirst = new CountDownLatch(1);
        CountDownLatch secondAttemptedLock = new CountDownLatch(1);
        CountDownLatch secondLocked = new CountDownLatch(1);
        try {
            Future<?> first = executor.submit(() -> inTransaction(() -> {
                registrations.lockSingleton().orElseThrow();
                firstLocked.countDown();
                await(releaseFirst);
                return null;
            }));
            assertTrue(firstLocked.await(2, TimeUnit.SECONDS));

            Future<?> second = executor.submit(() -> inTransaction(() -> {
                secondAttemptedLock.countDown();
                registrations.lockSingleton().orElseThrow();
                secondLocked.countDown();
                return null;
            }));
            assertTrue(secondAttemptedLock.await(2, TimeUnit.SECONDS));
            assertFalse(secondLocked.await(150, TimeUnit.MILLISECONDS));

            releaseFirst.countDown();
            first.get(2, TimeUnit.SECONDS);
            second.get(2, TimeUnit.SECONDS);
            assertTrue(secondLocked.await(2, TimeUnit.SECONDS));
        } finally {
            releaseFirst.countDown();
            executor.shutdownNow();
        }
    }

    private <T> T inTransaction(java.util.concurrent.Callable<T> work) throws Exception {
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return transaction.execute(status -> {
            try {
                return work.call();
            } catch (Exception exception) {
                throw new IllegalStateException(exception);
            }
        });
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(2, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Timed out waiting for the first transfer to release its lock");
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for the transfer lock", exception);
        }
    }
}
