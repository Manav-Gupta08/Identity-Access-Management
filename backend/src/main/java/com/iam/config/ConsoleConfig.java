package com.iam.config;

import jakarta.servlet.http.HttpServletRequest;
import java.time.Duration;
import java.util.List;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.resource.EncodedResourceResolver;
import org.springframework.web.servlet.resource.PathResourceResolver;
import org.springframework.web.servlet.resource.ResourceResolverChain;

/**
 * Serves the web console from the same origin as the API, so its cookies are never cross-site and no CORS is needed.
 * The build compresses every file once, which spares the server from doing it for each request.
 */
@Configuration
class ConsoleConfig implements WebMvcConfigurer {

    private static final String LOCATION = "classpath:/console/";
    private static final String ENTRY_PAGE = "index.html";

    @Override
    public void addViewControllers(ViewControllerRegistry registry) {
        registry.addViewController("/").setViewName("forward:/" + ENTRY_PAGE);
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        // Names of built assets contain a hash of their content, so a changed file is a new file.
        registry.addResourceHandler("/assets/**")
                .addResourceLocations(LOCATION + "assets/")
                .setCacheControl(
                        CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable())
                .resourceChain(true)
                .addResolver(new EncodedResourceResolver())
                .addResolver(new PathResourceResolver());
        // Lookups are not cached here: any path leads to the entry page, so callers could fill the cache at will.
        registry.addResourceHandler("/**")
                .addResourceLocations(LOCATION)
                .setCacheControl(CacheControl.noCache())
                .resourceChain(false)
                .addResolver(new EncodedResourceResolver())
                .addResolver(new PageResolver());
    }

    /** Answers with the entry page for the console's own addresses, which only its router in the browser knows. */
    private static final class PageResolver extends PathResourceResolver {

        /** Unknown addresses below these are mistakes of a program, which needs an error rather than a page. */
        private static final List<String> NOT_PAGES =
                List.of("api/", "oauth2/", "connect/", "userinfo", ".well-known/", "actuator/", "assets/");

        @Override
        protected Resource resolveResourceInternal(
                HttpServletRequest request,
                String path,
                List<? extends Resource> locations,
                ResourceResolverChain chain) {
            Resource file = super.resolveResourceInternal(request, path, locations, chain);
            if (file != null || NOT_PAGES.stream().anyMatch(path::startsWith)) {
                return file;
            }
            return super.resolveResourceInternal(request, ENTRY_PAGE, locations, chain);
        }
    }
}
