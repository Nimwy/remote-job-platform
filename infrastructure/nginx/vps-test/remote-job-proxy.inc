# Snippet chung cho reverse proxy tới container Docker trên loopback.
# Cài: sudo mkdir -p /etc/nginx/snippets
#      sudo install -m 644 infrastructure/nginx/vps-test/remote-job-proxy.inc \
#        /etc/nginx/snippets/remote-job-proxy.inc
proxy_http_version 1.1;
proxy_set_header Host $host;
proxy_set_header X-Real-IP $remote_addr;
proxy_set_header X-Forwarded-For $remote_addr;
proxy_set_header X-Forwarded-Proto $scheme;
proxy_set_header X-Request-Id $request_id;
proxy_connect_timeout 5s;
