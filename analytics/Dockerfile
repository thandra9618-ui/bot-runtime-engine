FROM python:3.12-slim
WORKDIR /app
COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt gunicorn
COPY analytics_service ./analytics_service
RUN useradd --system --uid 10002 analytics
USER analytics
EXPOSE 5001
CMD ["gunicorn", "-b", "0.0.0.0:5001", "-w", "2", "analytics_service.app:create_app()"]
