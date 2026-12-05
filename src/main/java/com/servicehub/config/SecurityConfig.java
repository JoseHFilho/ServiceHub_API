package com.servicehub.config;

import com.servicehub.security.DatabaseUserDetailsService;
import com.servicehub.security.PasswordHashService;
import com.servicehub.security.SecurityErrorHandler;
import com.servicehub.security.CurrentUserJwtConverter;
import com.servicehub.security.JwtProperties;
import com.servicehub.security.JwtService;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.NullSecurityContextRepository;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.server.resource.BearerTokenErrors;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;
import org.springframework.security.web.savedrequest.NullRequestCache;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

@Configuration
@EnableMethodSecurity
@org.springframework.scheduling.annotation.EnableScheduling
@EnableConfigurationProperties(JwtProperties.class)
public class SecurityConfig {
    @Bean("admissionClock")
    public java.time.Clock admissionClock() { return java.time.Clock.systemUTC(); }

    @Bean
    public AuthenticationManager authenticationManager(DatabaseUserDetailsService users, PasswordHashService encoder) {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider(users);
        provider.setPasswordEncoder(encoder);
        provider.setUserDetailsPasswordService(users);
        return new ProviderManager(provider);
    }

    @Bean
    UrlBasedCorsConfigurationSource corsConfigurationSource(
            @Value("${CORS_ALLOWED_ORIGINS:http://localhost:5173}") String origins) {
        var configuration = new CorsConfiguration();
        configuration.setAllowedOrigins(java.util.Arrays.stream(origins.split(","))
                .map(String::trim).filter(origin -> !origin.isEmpty()).toList());
        if (configuration.getAllowedOrigins().contains("*")) {
            throw new IllegalArgumentException("CORS_ALLOWED_ORIGINS deve conter origens explícitas.");
        }
        configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        configuration.setAllowedHeaders(List.of("Authorization", "Content-Type", "X-Request-Id"));
        configuration.setExposedHeaders(List.of("Location", "X-Request-Id"));
        var source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http, JwtService jwt,
            CurrentUserJwtConverter converter, SecurityErrorHandler errors, Environment environment,
            UrlBasedCorsConfigurationSource cors) throws Exception {
        boolean developmentDocs = environment.acceptsProfiles(Profiles.of("(dev | test) & !prod"));
        DefaultBearerTokenResolver resolver = new DefaultBearerTokenResolver();
        resolver.setAllowFormEncodedBodyParameter(false);
        resolver.setAllowUriQueryParameter(false);
        http
                .cors(config -> config.configurationSource(cors))
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .securityContext(context -> context.securityContextRepository(new NullSecurityContextRepository()))
                .requestCache(cache -> cache.requestCache(new NullRequestCache()))
                // Only explicitly supplied Authorization: Bearer authenticates requests.
                .csrf(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .exceptionHandling(exceptions -> exceptions.authenticationEntryPoint(errors).accessDeniedHandler(errors))
                .oauth2ResourceServer(oauth -> oauth
                        .bearerTokenResolver(request -> {
                            if (java.util.Collections.list(request.getHeaders("Authorization")).size() > 1) {
                                throw new OAuth2AuthenticationException(BearerTokenErrors.invalidRequest("Authorization inválido."));
                            }
                            return resolver.resolve(request);
                        })
                        .jwt(config -> config.decoder(jwt).jwtAuthenticationConverter(converter))
                        .authenticationEntryPoint(errors).accessDeniedHandler(errors))
                .authorizeHttpRequests(authorize -> {
                    authorize.dispatcherTypeMatchers(jakarta.servlet.DispatcherType.ERROR).permitAll();
                    authorize.requestMatchers(HttpMethod.GET, "/api/hello", "/api/status", "/api/csrf", "/actuator/health").permitAll()
                            .requestMatchers(HttpMethod.GET, "/api/v1/info", "/api/v1/services", "/api/v1/services/{id}",
                                    "/api/v1/services/{id}/reviews", "/api/v1/reviews/{id}",
                                    "/docs", "/api-docs", "/api-docs.yaml", "/api-docs/**", "/swagger-ui/**").permitAll()
                            .requestMatchers(HttpMethod.POST, "/api/users", "/api/auth/login",
                                    "/api/v1/auth/register", "/api/v1/auth/login").permitAll()
                            .requestMatchers(HttpMethod.POST, "/api/v1/services").hasRole("PROVIDER")
                            .requestMatchers(HttpMethod.POST, "/api/v1/service-requests", "/api/v1/service-requests/{id}/reviews")
                                    .hasAnyRole("CLIENT", "PROVIDER")
                            .requestMatchers(HttpMethod.GET, "/api/v1/users").hasRole("ADMIN")
                            .requestMatchers(HttpMethod.DELETE, "/api/v1/users/{id}").hasRole("ADMIN")
                            .requestMatchers(HttpMethod.PATCH, "/api/v1/users/{id}/role", "/api/v1/users/{id}/active").hasRole("ADMIN")
                            .requestMatchers("/actuator/metrics", "/actuator/metrics/**", "/actuator/prometheus").hasRole("ADMIN");
                    authorize.requestMatchers("/graphql/schema", "/graphql/schema/**").denyAll();
                    if (developmentDocs) authorize.requestMatchers("/graphiql", "/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs/**").permitAll();
                    else authorize.requestMatchers("/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs/**").hasRole("ADMIN");
                    if (!developmentDocs) authorize.requestMatchers("/graphiql", "/graphiql/**").denyAll();
                    authorize.anyRequest().authenticated();
                });
        return http.build();
    }
}
