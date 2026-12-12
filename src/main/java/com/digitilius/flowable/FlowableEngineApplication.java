// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: Apache-2.0
package com.digitilius.flowable;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * External Digitilius process engine: Spring Boot + the standard Flowable REST starter.
 * The host application's domain is not present here.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class FlowableEngineApplication {

    public static void main(String[] args) {
        SpringApplication.run(FlowableEngineApplication.class, args);
    }
}
