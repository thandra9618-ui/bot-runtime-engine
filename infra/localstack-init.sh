#!/bin/sh
# Runs inside LocalStack on startup: creates the same table and queues as infra/template.yaml.
set -e
awslocal dynamodb create-table --table-name bot-sessions \
  --attribute-definitions AttributeName=sessionId,AttributeType=S \
  --key-schema AttributeName=sessionId,KeyType=HASH --billing-mode PAY_PER_REQUEST
awslocal dynamodb update-time-to-live --table-name bot-sessions \
  --time-to-live-specification "Enabled=true,AttributeName=expiresAt"
awslocal sqs create-queue --queue-name bot-events-dlq
awslocal sqs create-queue --queue-name bot-events --attributes '{
  "ReceiveMessageWaitTimeSeconds":"20",
  "RedrivePolicy":"{\"deadLetterTargetArn\":\"arn:aws:sqs:eu-west-1:000000000000:bot-events-dlq\",\"maxReceiveCount\":\"5\"}"}'
echo "localstack ready"
