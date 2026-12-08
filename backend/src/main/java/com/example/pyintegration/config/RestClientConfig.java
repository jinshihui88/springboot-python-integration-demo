package com.example.pyintegration.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * 方式二：调用 Python FastAPI 服务的 HTTP 客户端。
 *
 * <p>使用 Spring Framework 6.1+ 提供的 {@link RestClient}，并显式设置连接与读取超时，
 * 避免 Python 服务异常时长时间占用 Tomcat 请求线程。
 */
@Configuration
public class RestClientConfig {

    @Bean
    public RestClient pythonRestClient(RestClient.Builder builder, PythonProperties properties) {
        PythonProperties.Service service = properties.getService();

        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(service.getConnectTimeout());
        requestFactory.setReadTimeout(service.getReadTimeout());

        return builder
                .baseUrl(service.getBaseUrl())
                .requestFactory(requestFactory)
                .defaultHeader(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                .build();
    }
}
