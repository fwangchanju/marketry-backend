package kr.co.marketry.domain.auth.config;

import kr.co.marketry.domain.auth.properties.AuthProperties;
import kr.co.marketry.domain.auth.service.AuthTokenFilter;
import kr.co.marketry.domain.auth.service.OriginCheckFilter;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

@Configuration
@EnableConfigurationProperties(AuthProperties.class)
public class AuthConfiguration {

    @Bean
    FilterRegistrationBean<AuthTokenFilter> authTokenFilterServletRegistration(AuthTokenFilter filter) {
        FilterRegistrationBean<AuthTokenFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }

    @Bean
    FilterRegistrationBean<OriginCheckFilter> originCheckFilterServletRegistration(OriginCheckFilter filter) {
        FilterRegistrationBean<OriginCheckFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }

    @Bean
    SecurityFilterChain authSecurityFilterChain(
            HttpSecurity http, AuthTokenFilter authTokenFilter, OriginCheckFilter originCheckFilter) throws Exception {
        return http.csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(authorize -> authorize
                        .requestMatchers("/api/auth/**", "/actuator/health")
                        .permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/metrics/client-events", "/api/metrics/login-events")
                        .permitAll()
                        .requestMatchers(HttpMethod.OPTIONS, "/**")
                        .permitAll()
                        .requestMatchers("/api/admin/**")
                        .hasRole("ADMIN")
                        // 종목명 약칭 지정은 관리자 전용이다 — 종목 이름을 바꿔 악용할 소지가 있어 일반 사용자에게 열지 않는다.
                        // 아래 /api/mine/** 규칙보다 앞에 둬야 한다(먼저 일치한 규칙이 적용된다).
                        .requestMatchers(
                                "/api/mine/stock-groups/*/alias",
                                "/api/mine/stock-sectors/*/alias",
                                "/api/custom/stock-sectors/*/alias")
                        .hasRole("ADMIN")
                        // 일본·미국 내 기준도 2026-12-06부터 로그인한 회원 모두가 쓴다(사용자 결정). 예전에는 관리자만 썼다.
                        // /api/custom과 이름이 sector인 주소는 옛 주소다. 컨트롤러가 옛 주소를 다 받는 동안 규칙도 똑같이 건다.
                        .requestMatchers("/api/mine/**", "/api/settings/**", "/api/custom/**")
                        .authenticated()
                        // 일본·미국 조회(GET)는 2026-11-16부터, 대만은 2026-12-11부터 비로그인도 본다(사용자 결정, 전체 공개). 그 밖의 메서드는 로그인이 필요하다.
                        .requestMatchers(HttpMethod.GET, "/api/japan/**", "/api/usa/**", "/api/taiwan/**")
                        .permitAll()
                        .requestMatchers("/api/japan/**", "/api/usa/**", "/api/taiwan/**")
                        .authenticated()
                        .requestMatchers("/api/profile", "/api/profile/**")
                        .authenticated()
                        .requestMatchers(HttpMethod.GET, "/**")
                        .permitAll()
                        .requestMatchers(HttpMethod.HEAD, "/**")
                        .permitAll()
                        .anyRequest()
                        .authenticated())
                .exceptionHandling(exceptions ->
                        exceptions.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
                .addFilterBefore(authTokenFilter, UsernamePasswordAuthenticationFilter.class)
                .addFilterAfter(originCheckFilter, AuthTokenFilter.class)
                .build();
    }
}
