pipeline {
    agent {
        label 'neuroforge-m2'
    }

    options {
        timestamps()
        skipDefaultCheckout(true)
        disableConcurrentBuilds(abortPrevious: true)
        timeout(time: 45, unit: 'MINUTES')
    }

    parameters {
        string(
            name: 'NEUROFORGE_CORRELATION_UUID',
            defaultValue: '',
            description: 'NeuroForge BuildAttempt Correlation UUID'
        )

        string(
            name: 'ENVIRONMENT',
            defaultValue: 'DEVELOPMENT',
            description: 'Target deployment environment'
        )
    }

    stages {
        stage('Checkout Repository') {
            steps {
                checkout scm

                script {
                    echo "Repository: ${env.JOB_NAME}"
                    echo "Branch: ${env.BRANCH_NAME ?: env.GIT_BRANCH}"
                    echo "Commit: ${env.GIT_COMMIT}"
                }
            }
        }

        stage('Validate Build Environment') {
            steps {
                sh '''
                    set -eu

                    echo "Validating Java and Maven..."
                    java -version
                    mvn -version

                    JAVA_VERSION=$(java -XshowSettings:properties -version 2>&1 \
                        | awk -F'= ' '/java.specification.version/ {print $2}')

                    if [ "$JAVA_VERSION" != "25" ]; then
                        echo "Expected Java 25, found $JAVA_VERSION"
                        exit 1
                    fi

                    echo "Validating Node.js and npm..."
                    NODE_VERSION=$(node --version)
                    NPM_VERSION=$(npm --version)

                    case "$NODE_VERSION" in
                        v22.*) ;;
                        *)
                            echo "Expected Node.js 22, found $NODE_VERSION"
                            exit 1
                            ;;
                    esac

                    echo "Java: $JAVA_VERSION"
                    echo "Node.js: $NODE_VERSION"
                    echo "npm: $NPM_VERSION"

                    echo "Build environment validation successful."
                '''
            }
        }

        stage('CI Jobs') {
            parallel {
                stage('Backend Tests') {
                    steps {
                        sh '''
                            mvn -B -ntp \
                                -f backend/pom.xml \
                                test
                        '''
                    }

                    post {
                        always {
                            junit(
                                testResults: 'backend/target/surefire-reports/*.xml',
                                allowEmptyResults: true
                            )
                        }
                    }
                }

                stage('Frontend Build') {
                    steps {
                        dir('frontend') {
                            sh '''
                                npm ci
                                npm run build
                            '''
                        }
                    }
                }
            }
        }
    }

    post {
        success {
            echo 'NeuroForge Nexus CI completed successfully.'
        }

        failure {
            echo 'NeuroForge Nexus CI failed.'
        }

        aborted {
            echo 'NeuroForge Nexus CI was aborted.'
        }

        always {
            echo "Build Number: ${env.BUILD_NUMBER}"
            echo "Correlation UUID: ${params.NEUROFORGE_CORRELATION_UUID}"
            echo "Environment: ${params.ENVIRONMENT}"
            echo "Build Result: ${currentBuild.currentResult}"
        }
    }
}
