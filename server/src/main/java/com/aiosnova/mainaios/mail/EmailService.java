package com.aiosnova.mainaios.mail;

public interface EmailService {

    void send(String to, String subject, String body);
}
