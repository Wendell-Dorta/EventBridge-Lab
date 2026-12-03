FROM ruby:3.3-slim

WORKDIR /app

RUN apt-get update -qq && \
    apt-get install --no-install-recommends -y build-essential libpq-dev libyaml-dev && \
    rm -rf /var/lib/apt/lists/*

COPY Gemfile ./
RUN bundle install --jobs 4 --retry 3

COPY . .
RUN sed -i 's/\r$//' bin/* && chmod +x bin/* && \
    groupadd -r railsuser && useradd -r -g railsuser -m railsuser && \
    mkdir -p tmp log && chown -R railsuser:railsuser /app

USER railsuser
EXPOSE 3001

ENTRYPOINT ["/app/bin/docker-entrypoint"]
CMD ["server"]
