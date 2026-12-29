package com.stelline.auth.config;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.http.HttpStatus;
import com.stelline.auth.filter.CollectorTokenAuthFilter;
import tools.jackson.databind.json.JsonMapper;


@Configuration
@EnableWebSecurity
public class SecurityConfig {

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    SecurityContextRepository securityContextRepository() {
        return new HttpSessionSecurityContextRepository();
    }

    @Bean
    SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            JsonMapper jsonMapper,
            CollectorAuthProperties collectorAuthProperties
    ) throws Exception {
        return http
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .csrf(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .authorizeHttpRequests(auth -> auth
                                       .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                                       .requestMatchers(HttpMethod.GET ,
                                                        "/api/v1/timeline-events/**",
                                                        "/actuator/health",
                                                        "/actuator/prometheus").permitAll()
                                       .requestMatchers(HttpMethod.POST,
                                                        "/api/v1/admin/auth/login",
                                                        "/api/v1/admin/auth/logout",
                                                        "/api/v1/notifications/naver-cafe",
                                                        "/api/v1/notifications/heartbeat",
                                                        "/api/v1/visits").permitAll()
                                       .requestMatchers(HttpMethod.GET,
                                                        "/api/v1/admin/auth/me").permitAll()
                                        .requestMatchers("/api/v1/admin/**",
                                                         "/api/v1/naver/**").hasRole("ADMIN")
                                        .anyRequest().denyAll()
                                        )
                .addFilterBefore(
                        new CollectorTokenAuthFilter(collectorAuthProperties, jsonMapper),
                        UsernamePasswordAuthenticationFilter.class
                )
                .exceptionHandling(ex -> ex
                               .authenticationEntryPoint((request, response, authException) -> {
                                   response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                                   response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
                                   response.setCharacterEncoding("UTF-8");
                                   ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                                       HttpStatus.UNAUTHORIZED,"관리자 인증이 필요합니다."
                                   );
                                   jsonMapper.writeValue(response.getWriter(),problem);
                               })
                              )
                .build();
    }
}
