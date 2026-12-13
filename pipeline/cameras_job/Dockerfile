# blindspot-cameras: hourly camera deltas for published region packs.
# Build from pipeline/:  docker build -f cameras_job/Dockerfile -t blindspot-cameras .
# Stdlib-only Python; runs as uid 10001 with a read-only root filesystem. Writes only to /data.
FROM python:3.12-alpine

ENV PYTHONDONTWRITEBYTECODE=1 PYTHONUNBUFFERED=1 PACKS_DIR=/data
WORKDIR /app
COPY blindspot_pipeline/__init__.py blindspot_pipeline/cameras.py /app/blindspot_pipeline/
COPY cameras_job/job.py /app/cameras_job/job.py
RUN python -m compileall -q /app \
 && addgroup -g 10001 blindspot && adduser -D -H -u 10001 -G blindspot blindspot \
 && chmod -R a+rX /app
USER 10001:10001
VOLUME ["/data"]
ENTRYPOINT ["python", "/app/cameras_job/job.py"]
CMD ["--loop"]
