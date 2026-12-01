package in.datastraw.roster.config;

import java.util.concurrent.TimeUnit;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.CacheControl;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Cache policy for the bundled SPA.
 *
 * Vite writes content-hashed files into {@code /assets}, so those can be cached forever:
 * a new build produces a new filename. {@code index.html} must not be cached, otherwise
 * a browser keeps loading the previous bundle and never sees the new asset names. Spring
 * Boot's default handler already serves {@code index.html} without a long cache; this
 * class only overrides the {@code /assets/**} subtree with an immutable policy.
 */
@Configuration
public class StaticResourceConfig implements WebMvcConfigurer {

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        registry.addResourceHandler("/assets/**")
                .addResourceLocations("classpath:/static/assets/")
                .setCacheControl(CacheControl.maxAge(365, TimeUnit.DAYS)
                        .cachePublic()
                        .immutable());
    }
}
