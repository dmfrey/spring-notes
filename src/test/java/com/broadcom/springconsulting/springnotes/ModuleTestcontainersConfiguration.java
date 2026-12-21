package com.broadcom.springconsulting.springnotes;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.testcontainers.rabbitmq.RabbitMQContainer;
import org.testcontainers.utility.DockerImageName;

// The services an @ApplicationModuleTest of the notes module needs: Postgres (event store,
// projection, Modulith's event_publication) and RabbitMQ (the note_events outbox poller is part of
// the module and publishes to it). Deliberately without Ollama and the Grafana LGTM stack that
// TestcontainersConfiguration adds for a full @SpringBootTest - a module test exercises one
// module's beans, and these two are all the notes module touches.
@TestConfiguration(proxyBeanMethods = false)
@Import(DataTestcontainersConfiguration.class)
public class ModuleTestcontainersConfiguration {

	@Bean
	@ServiceConnection
	RabbitMQContainer rabbitMQContainer() {
		return new RabbitMQContainer(DockerImageName.parse("rabbitmq:4-management"));
	}

}
