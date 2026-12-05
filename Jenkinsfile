// Declarative pipeline mirroring the GitHub Actions workflow, for teams on Jenkins.
pipeline {
    agent any
    options {
        timestamps()
        timeout(time: 30, unit: 'MINUTES')
        buildDiscarder(logRotator(numToKeepStr: '20'))
    }
    environment {
        IMAGE = "bot-runtime:${env.BUILD_NUMBER}"
    }
    stages {
        stage('Build & test (Java)') {
            agent { docker { image 'maven:3.9-eclipse-temurin-21'; reuseNode true } }
            steps {
                sh 'mvn -B -f runtime/pom.xml verify'
            }
            post {
                always { junit 'runtime/target/surefire-reports/*.xml' }
            }
        }
        stage('Test (Python analytics)') {
            agent { docker { image 'python:3.12-slim'; reuseNode true } }
            steps {
                sh '''
                  pip install -q -r analytics/requirements-dev.txt
                  ruff check analytics/analytics_service analytics/tests --config analytics/ruff.toml
                  pytest -q analytics/tests --junitxml=analytics-results.xml
                '''
            }
            post {
                always { junit 'analytics-results.xml' }
            }
        }
        stage('NLU quality gate') {
            agent { docker { image 'maven:3.9-eclipse-temurin-21'; reuseNode true } }
            steps {
                sh '''
                  java -cp runtime/target/classes io.github.thandra.botruntime.tools.NluEvalCli eval/nlu_holdout.tsv holdout.tsv
                  apt-get -qq update >/dev/null && apt-get -qq install -y python3 >/dev/null
                  cd analytics && python3 -c "
from analytics_service import nlu_eval
r = nlu_eval.report(nlu_eval.load('../holdout.tsv'))
print(r['accuracy'], r['wrong_intent'])
assert r['wrong_intent'] == 0 and r['accuracy'] >= 0.90"
                '''
            }
        }
        stage('Infra lint') {
            agent { docker { image 'python:3.12-slim'; reuseNode true } }
            steps {
                sh 'pip install -q cfn-lint && cfn-lint infra/template.yaml'
            }
        }
        stage('Docker image') {
            steps {
                sh 'docker build -t $IMAGE ./runtime'
            }
        }
        stage('Deploy to dev') {
            when { branch 'main' }
            steps {
                input message: 'Deploy data plane + runtime to dev?', ok: 'Deploy'
                sh '''
                  aws cloudformation deploy --template-file infra/template.yaml \
                    --stack-name bot-runtime-dev --parameter-overrides Stage=dev --capabilities CAPABILITY_IAM
                '''
            }
        }
    }
}
