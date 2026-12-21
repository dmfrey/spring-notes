package com.broadcom.springconsulting.springnotes.chat.configuration;

import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;

// Scopes component scanning to the chat module. Chat has no messaging infrastructure of its own
// any more: it used to declare a RabbitMQ queue bound to notes' exchange, and now it receives
// notes' events in-process (see adapter.in.event.NoteIndexEventListener), so this class no longer
// knows notes' exchange or any other notes configuration.
@Configuration
@ComponentScan( basePackages = "com.broadcom.springconsulting.springnotes.chat" )
public class ChatConfiguration {

}
