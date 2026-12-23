FROM python:3.13-slim
WORKDIR /app
RUN pip install --no-cache-dir 'psycopg[binary]==3.2.13'
COPY gateway.py ./
USER 10001:10001
CMD ["python", "-B", "gateway.py"]
