package com.example.reservations;
import com.tngtech.archunit.junit.*;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
@AnalyzeClasses(packages = "com.example.reservations", importOptions = com.tngtech.archunit.core.importer.ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {
    @ArchTest static final ArchRule broker_stays_outside_core = noClasses().that().resideInAnyPackage("..domain..", "..application..")
            .should().dependOnClassesThat().resideInAnyPackage("com.rabbitmq..", "org.springframework.amqp..");
    @ArchTest static final ArchRule security_stays_outside_core = noClasses().that().resideInAnyPackage("..domain..", "..application..")
            .should().dependOnClassesThat().resideInAnyPackage("org.springframework.security..", "..infrastructure.security..");
    @ArchTest static final ArchRule caches_stay_out_of_core = noClasses().that().resideInAnyPackage("..domain..", "..application..")
            .should().dependOnClassesThat().resideInAnyPackage("org.springframework.cache..", "org.springframework.data.redis..",
                    "io.lettuce..", "..infrastructure.adapter.out.cache..");
    @ArchTest static final ArchRule caches_cannot_accept_personal_models = noClasses().that().resideInAPackage("..infrastructure.adapter.out.cache..")
            .should().dependOnClassesThat().resideInAnyPackage("..domain.model..", "..infrastructure.adapter.in.rest..");
    @ArchTest static final ArchRule resilience_stays_outside_core = noClasses().that().resideInAnyPackage("..domain..", "..application..")
            .should().dependOnClassesThat().resideInAnyPackage("io.github.resilience4j..", "..infrastructure.resilience..");
    /** Etapa 18: ninguna escritura se reintenta en proceso. La librería de reintentos sólo puede vivir en el adaptador del GET del catálogo. */
    @ArchTest static final ArchRule retries_exist_only_for_the_idempotent_catalog_get = noClasses()
            .that().resideOutsideOfPackages("..infrastructure.adapter.out.airport..", "..infrastructure.resilience..", "..infrastructure.config..")
            .should().dependOnClassesThat().resideInAnyPackage("io.github.resilience4j.retry..");
    @ArchTest static final ArchRule domain_is_pure = noClasses().that().resideInAPackage("..domain..")
            .should().dependOnClassesThat().resideInAnyPackage("jakarta.persistence..", "org.springframework..",
                    "..application..", "..infrastructure..");
    @ArchTest static final ArchRule application_is_pure = noClasses().that().resideInAPackage("..application..")
            .should().dependOnClassesThat().resideInAnyPackage("jakarta.persistence..", "org.springframework..", "..infrastructure..");
    @ArchTest static final ArchRule jpa_does_not_escape = noClasses().that().resideOutsideOfPackage("..infrastructure.adapter.out.persistence..")
            .should().dependOnClassesThat().resideInAnyPackage("jakarta.persistence..", "..infrastructure.adapter.out.persistence..");
    @ArchTest static final ArchRule web_stays_in_infrastructure = noClasses().that().resideOutsideOfPackage("..infrastructure..")
            .should().dependOnClassesThat().resideInAnyPackage("org.springframework.web..", "org.springframework.http..");
    @ArchTest static final ArchRule controllers_use_input_ports_only = noClasses().that().haveSimpleNameEndingWith("Controller")
            .and().resideInAPackage("..infrastructure.adapter.in.rest..")
            .should().dependOnClassesThat().resideInAnyPackage("..application.service..", "..application.port.out..", "..infrastructure.adapter.out..");

    // Etapa 19 (docs/19-observabilidad.md §9): la observabilidad es infraestructura.
    @ArchTest static final ArchRule domain_neither_logs_nor_measures = noClasses().that().resideInAPackage("..domain..")
            .should().dependOnClassesThat().resideInAnyPackage("org.slf4j..", "ch.qos.logback..", "io.micrometer..", "org.apache.logging..");
    /** application puede registrar decisiones de negocio por la API de SLF4J, pero no conoce el MDC, el backend ni las métricas. */
    @ArchTest static final ArchRule application_logs_only_through_the_slf4j_api = noClasses().that().resideInAPackage("..application..")
            .should().dependOnClassesThat().haveFullyQualifiedName("org.slf4j.MDC")
            .orShould().dependOnClassesThat().resideInAnyPackage("ch.qos.logback..", "io.micrometer..", "org.apache.logging..");
}
