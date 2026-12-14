# The Twistgrip API: one small binary. Build context is services/api.
FROM rust:1-slim-bookworm AS build
WORKDIR /src
COPY Cargo.toml Cargo.lock ./
# Build the dependencies first so code changes rebuild quickly.
RUN mkdir -p src examples && echo 'fn main() {}' > src/main.rs && echo '' > src/lib.rs \
 && cargo build --release --locked && rm -rf src target/release/deps/twistgrip_api* target/release/twistgrip-api*
COPY src src
COPY migrations migrations
RUN touch src/main.rs src/lib.rs && cargo build --release --locked

FROM debian:bookworm-slim
RUN useradd --system --uid 10001 twistgrip
COPY --from=build /src/target/release/twistgrip-api /usr/local/bin/twistgrip-api
USER twistgrip
ENV PORT=8080
EXPOSE 8080
HEALTHCHECK --interval=30s --timeout=3s CMD ["/usr/local/bin/twistgrip-api", "--health"]
CMD ["twistgrip-api"]
