# Blindspot region-pack builder: Valhalla 3.9.2 (the version Rallista valhalla-mobile 0.6.6
# bundles, so the tile format matches the app) plus osmium, pyosmium and the pmtiles CLI.
FROM ghcr.io/valhalla/valhalla:3.9.2

ARG PMTILES_VERSION=1.31.2
RUN apt-get update \
 && apt-get install -y --no-install-recommends osmium-tool python3-pip python3-cryptography \
      curl ca-certificates sqlite3 time \
 && pip3 install --no-cache-dir --break-system-packages "osmium>=4.0,<5" pytest \
 && curl -fsSL "https://github.com/protomaps/go-pmtiles/releases/download/v${PMTILES_VERSION}/go-pmtiles_${PMTILES_VERSION}_Linux_x86_64.tar.gz" \
      | tar -xz -C /usr/local/bin pmtiles \
 && rm -rf /var/lib/apt/lists/*

WORKDIR /app
COPY blindspot_pipeline /app/blindspot_pipeline
COPY tests /app/tests
RUN chmod -R a+rX /app
ENV PYTHONPATH=/app PYTHONUNBUFFERED=1
ENTRYPOINT ["python3", "-m", "blindspot_pipeline"]
