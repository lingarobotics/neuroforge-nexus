pipeline {
    agent any

    parameters {
        string(name: 'NEUROFORGE_CORRELATION_UUID', defaultValue: '', description: 'NeuroForge BuildAttempt Correlation UUID')
        choice(name: 'TARGET_ENV', choices: ['DEVELOPMENT', 'TESTING', 'STAGING', 'PRODUCTION'], description: 'Target Environment')
    }

    stages {
        stage('Build & Test') {
            steps {
                dir('backend') {
                    sh 'mvn -B test'
                }
            }
        }

        stage('SonarQube Analysis') {
            when {
                expression { env.SONAR_HOST_URL?.trim() }
            }
            steps {
                dir('backend') {
                    withCredentials([string(credentialsId: 'sonarqube-token', variable: 'SONAR_TOKEN')]) {
                        sh 'mvn -B sonar:sonar -Dsonar.host.url=${SONAR_HOST_URL}'
                    }
                }
            }
        }

        stage('Build & Push OCI Image') {
            when {
                expression { env.OCI_IMAGE_REPO?.trim() }
            }
            steps {
                sh """
                    docker build --label org.neuroforge.correlation_uuid=${params.NEUROFORGE_CORRELATION_UUID} -t ${env.OCI_IMAGE_REPO}:${env.BUILD_NUMBER} ./backend
                    docker push ${env.OCI_IMAGE_REPO}:${env.BUILD_NUMBER}
                """
            }
        }
    }
}
