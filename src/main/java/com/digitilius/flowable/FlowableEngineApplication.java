// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: Apache-2.0
package com.digitilius.flowable;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * Внешний движок процессов Digitilius: Spring Boot + стандартный Flowable REST-стартер.
 * Предметной области хозяина здесь нет.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class FlowableEngineApplication {

    public static void main(String[] args) {
        SpringApplication.run(FlowableEngineApplication.class, args);
    }
}
