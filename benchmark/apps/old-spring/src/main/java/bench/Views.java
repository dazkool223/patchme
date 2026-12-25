package bench;

import java.util.Map;
import javax.servlet.ServletContext;
import javax.servlet.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.*;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.*;
import org.thymeleaf.templateresolver.*;

@RestController
public class Views implements WebMvcConfigurer {
    private final TemplateEngine engine = new TemplateEngine();

    @GetMapping("/views/hello")
    String hello(@RequestParam String name) {
        Context context = new Context();
        context.setVariable("name", name);
        return engine.process("<b th:text='${name}'></b>", context);
    }

    @GetMapping("/views/web")
    String web(HttpServletRequest request, HttpServletResponse response, ServletContext servlet) {
        WebContext context = new WebContext(request, response, servlet);
        return engine.process("<b></b>", context);
    }

    @GetMapping("/views/resolver")
    void resolver() {
        StringTemplateResolver resolver = new StringTemplateResolver();
        resolver.setCacheable(false);
        engine.setTemplateResolver(resolver);
    }

    @GetMapping("/views/servlet-resolver")
    void servletResolver(HttpServletRequest request) {
        engine.setTemplateResolver(new ServletContextTemplateResolver(request.getServletContext()));
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new Timer()).addPathPatterns("/views/**");
    }

    @Override
    public void configurePathMatch(PathMatchConfigurer configurer) {
        configurer.setUseTrailingSlashMatch(true);
    }

    static class Timer implements HandlerInterceptor {
        @Override
        public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
            request.setAttribute("start", System.nanoTime());
            return true;
        }
    }
}
