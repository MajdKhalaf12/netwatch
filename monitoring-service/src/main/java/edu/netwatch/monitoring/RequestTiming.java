package edu.netwatch.monitoring;

import jakarta.servlet.http.*;
import org.slf4j.*;
import org.springframework.core.MethodParameter;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.*;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

@RestControllerAdvice
public class RequestTiming implements WebMvcConfigurer, HandlerInterceptor, ResponseBodyAdvice<Object> {
    private static final Logger log = LoggerFactory.getLogger(RequestTiming.class);
    private static final String START = RequestTiming.class.getName();

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(this).addPathPatterns("/api/**");
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        request.setAttribute(START, System.nanoTime());
        log.debug("{} {} client={}", request.getMethod(), request.getRequestURI(), request.getRemoteAddr());
        return true;
    }

    @Override
    public boolean supports(MethodParameter type, Class<? extends HttpMessageConverter<?>> converter) { return true; }

    // The JSON converter can commit the response before postHandle runs.
    @Override
    public Object beforeBodyWrite(Object body, MethodParameter type, MediaType media,
                                  Class<? extends HttpMessageConverter<?>> converter,
                                  ServerHttpRequest request, ServerHttpResponse response) {
        if (request instanceof ServletServerHttpRequest servlet) {
            addTiming(servlet.getServletRequest(), response.getHeaders()::set);
        }
        return body;
    }

    @Override
    public void postHandle(HttpServletRequest request, HttpServletResponse response, Object handler,
                           org.springframework.web.servlet.ModelAndView view) {
        if (!response.isCommitted()) addTiming(request, response::setHeader);
    }

    private void addTiming(HttpServletRequest request, java.util.function.BiConsumer<String, String> header) {
        if (request.getAttribute(START) instanceof Long start) {
            header.accept("X-Response-Time", (System.nanoTime() - start) / 1_000_000.0 + "ms");
        }
    }
}
