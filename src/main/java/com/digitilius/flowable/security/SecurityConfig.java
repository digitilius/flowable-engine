// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: Apache-2.0
package com.digitilius.flowable.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;

/**
 * HTTP Basic with two accounts (APP, ADMIN). Service health is open for orchestrator probes,
 * everything else is protected. The Flowable management API (jobs, retry, engine properties) is ADMIN only.
 */
@Configuration
public class SecurityConfig {

    static final String ROLE_APP = "APP";
    static final String ROLE_ADMIN = "ADMIN";

    @Bean
    PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    @Bean
    UserDetailsService userDetailsService(EngineSecurityProperties props, PasswordEncoder encoder) {
        return new InMemoryUserDetailsManager(
                User.withUsername(props.app().username())
                        .password(encoder.encode(props.app().password()))
                        .roles(ROLE_APP)
                        .build(),
                User.withUsername(props.admin().username())
                        .password(encoder.encode(props.admin().password()))
                        .roles(ROLE_ADMIN)
                        .build());
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .httpBasic(Customizer.withDefaults())
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
                        .requestMatchers(
                                "/process-api/management/**",
                                "/dmn-api/management/**",
                                "/cmmn-api/cmmn-management/**",
                                "/cmmn-api/management/**")
                        .hasRole(ROLE_ADMIN)
                        .requestMatchers(
                                "/process-api/**",
                                "/external-job-api/**",
                                "/dmn-api/**",
                                "/cmmn-api/**")
                        .hasAnyRole(ROLE_APP, ROLE_ADMIN)
                        .anyRequest().denyAll());
        return http.build();
    }
}
