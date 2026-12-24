FROM python:3.12-alpine

RUN apk add --no-cache git bash curl jq openssh-client nodejs ruby ruby-minitest \
    && adduser -D -u 1000 -h /workspaces forge \
    && mkdir -p /workspaces \
    && chown -R forge:forge /workspaces

WORKDIR /opt/sandbox
COPY server.py ./server.py

USER forge
ENV HOME=/workspaces
EXPOSE 8002

CMD ["python3", "server.py"]
