package com.kioskpos.web;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableAsync
@EnableScheduling
public class KioskposWebBackendApplication {

    public static void main(String[] args) {
        // La página del BCV no envía su certificado intermedio. Con esto Java lo descarga de la
        // dirección que trae el propio certificado (AIA) y la conexión se sigue VERIFICANDO contra
        // las raíces de confianza: no se apaga ninguna validación.
        System.setProperty("com.sun.security.enableAIAcaIssuers", "true");
        SpringApplication.run(KioskposWebBackendApplication.class, args);
    }
}
