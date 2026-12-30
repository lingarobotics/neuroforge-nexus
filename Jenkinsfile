
pipeline {
    agent {
        label 'neuroforge-m2'
    }

    options {
        skipDefaultCheckout(true)
    }

    parameters {
        string(
            name: 'NEUROFORGE_CORRELATION_UUID',
            defaultValue: '',
            description: 'NeuroForge BuildAttempt Correlation UUID'
        )

        string(
            name: 'TARGET_ENV',
            defaultValue: 'DEVELOPMENT',
            description: 'Target deployment environment'
        )
    }

    stages {
        stage('Checkout Repository') {
            steps {
                checkout scm
            }
        }

        stage('Build & Test') {
            parallel {
                stage('Backend Tests') {
                    steps {
                        echo 'Running backend tests with Java 25 and Maven'

                        sh 'java -version'
                        sh 'mvn -version'

                        sh 'mvn -B -ntp -f backend/pom.xml test'
                    }
                }

                stage('Frontend Build') {
                    steps {
                        echo 'Building frontend with Node.js 22 and npm'

                        dir('frontend') {
                            sh 'node --version'
                            sh 'npm --version'

                            sh 'npm ci'
                            sh 'npm run build'
                        }
                    }
                }
            }
        }
    }
}
