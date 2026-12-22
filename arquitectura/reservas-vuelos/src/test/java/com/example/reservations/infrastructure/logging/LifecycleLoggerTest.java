package com.example.reservations.infrastructure.logging;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

/** El contexto hijo del puerto de gestión no debe duplicar app.stopping (visto en un arranque real). */
class LifecycleLoggerTest {

    @Test
    void closingParentAndChildLogsStoppingOnce() {
        var logger = (Logger) LoggerFactory.getLogger("app.lifecycle");
        var appender = new ListAppender<ILoggingEvent>();
        appender.start();
        logger.addAppender(appender);
        try {
            var parent = new AnnotationConfigApplicationContext();
            parent.register(LifecycleLogger.class);
            parent.refresh();
            var child = new AnnotationConfigApplicationContext();
            child.setParent(parent);
            child.refresh();

            child.close();
            parent.close();

            assertThat(appender.list)
                    .filteredOn(e -> e.getFormattedMessage().contains("Apagado ordenado"))
                    .hasSize(1);
        } finally {
            logger.detachAppender(appender);
        }
    }
}
