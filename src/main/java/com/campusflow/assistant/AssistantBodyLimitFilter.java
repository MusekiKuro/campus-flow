package com.campusflow.assistant;

import com.campusflow.shared.ApiProblem;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.ObjectMapper;

/** Caps the raw serialized request before Jackson allocates DTO fields. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
class AssistantBodyLimitFilter extends OncePerRequestFilter {

    private static final long MAX_BODY_BYTES = 128 * 1024;
    private static final ScheduledExecutorService BODY_DEADLINES = Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "assistant-request-deadline");
        thread.setDaemon(true);
        return thread;
    });
    private final ObjectMapper mapper;
    private final Duration maxBodyReadTime;

    @Autowired
    AssistantBodyLimitFilter(ObjectMapper mapper) {
        this(mapper, Duration.ofSeconds(30));
    }

    AssistantBodyLimitFilter(ObjectMapper mapper, Duration maxBodyReadTime) {
        this.mapper = mapper;
        this.maxBodyReadTime = maxBodyReadTime;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getServletPath();
        if (path == null || path.isEmpty()) path = request.getRequestURI().substring(request.getContextPath().length());
        return !"POST".equals(request.getMethod()) || !path.matches("/api/projects/[^/]+/assistant/(chat|mentor-brief)");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, jakarta.servlet.FilterChain chain)
        throws jakarta.servlet.ServletException, IOException {
        if (request.getContentLengthLong() > MAX_BODY_BYTES) {
            invalid(response);
            return;
        }
        BoundedRequest bounded = new BoundedRequest(request, maxBodyReadTime);
        try {
            chain.doFilter(bounded, response);
        } catch (BodyTooLargeException | BodyTimeoutException exception) {
            invalid(response);
        } finally {
            bounded.cancelDeadline();
        }
    }

    private void invalid(HttpServletResponse response) throws IOException {
        response.setStatus(400);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        mapper.writeValue(
            response.getOutputStream(),
            new ApiProblem(400, "request.invalid", Map.of(), List.of(), UUID.randomUUID().toString())
        );
    }

    private static final class BoundedRequest extends HttpServletRequestWrapper {

        private final AtomicLong bytesRead = new AtomicLong();
        private final AtomicBoolean timedOut = new AtomicBoolean();
        private ServletInputStream bounded;
        private ScheduledFuture<?> timeout;
        private final Duration maxReadTime;

        BoundedRequest(HttpServletRequest request, Duration maxReadTime) {
            super(request);
            this.maxReadTime = maxReadTime;
        }

        @Override
        public ServletInputStream getInputStream() throws IOException {
            if (bounded == null) {
                ServletInputStream delegate = super.getInputStream();
                timeout = BODY_DEADLINES.schedule(
                    () -> {
                        timedOut.set(true);
                        try {
                            delegate.close();
                        } catch (IOException ignored) {
                            /* Closing wakes a blocked request-body read. */
                        }
                    },
                    maxReadTime.toMillis(),
                    TimeUnit.MILLISECONDS
                );
                bounded = new ServletInputStream() {
                    @Override
                    public int read() throws IOException {
                        checkTimeout();
                        try {
                            int value = delegate.read();
                            checkTimeout();
                            if (value != -1) count(1);
                            return value;
                        } catch (IOException failure) {
                            if (timedOut.get()) throw new BodyTimeoutException();
                            throw failure;
                        }
                    }

                    @Override
                    public int read(byte[] buffer, int offset, int length) throws IOException {
                        checkTimeout();
                        try {
                            int count = delegate.read(buffer, offset, length);
                            checkTimeout();
                            if (count > 0) count(count);
                            return count;
                        } catch (IOException failure) {
                            if (timedOut.get()) throw new BodyTimeoutException();
                            throw failure;
                        }
                    }

                    private void checkTimeout() throws BodyTimeoutException {
                        if (timedOut.get()) throw new BodyTimeoutException();
                    }

                    private void count(int amount) throws BodyTooLargeException {
                        if (bytesRead.addAndGet(amount) > MAX_BODY_BYTES) throw new BodyTooLargeException();
                    }

                    @Override
                    public boolean isFinished() {
                        return delegate.isFinished();
                    }

                    @Override
                    public boolean isReady() {
                        return delegate.isReady();
                    }

                    @Override
                    public void setReadListener(ReadListener listener) {
                        delegate.setReadListener(listener);
                    }
                };
            }
            return bounded;
        }

        void cancelDeadline() {
            if (timeout != null) timeout.cancel(false);
        }

        @Override
        public BufferedReader getReader() throws IOException {
            String encoding = getCharacterEncoding();
            Charset charset = encoding == null ? Charset.defaultCharset() : Charset.forName(encoding);
            return new BufferedReader(new InputStreamReader(getInputStream(), charset));
        }
    }

    private static final class BodyTooLargeException extends IOException {

        private static final long serialVersionUID = 1L;
    }

    private static final class BodyTimeoutException extends IOException {

        private static final long serialVersionUID = 1L;
    }
}
