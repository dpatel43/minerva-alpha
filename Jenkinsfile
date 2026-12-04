pipeline {
    agent any

    environment {
        DOCKER_IMAGE_NAME = 'dharmesh12/stockpilot'
        // Same Docker Hub credentials as the minervafinance pipeline
        DOCKER_CRED_ID = 'Jenkins_Dockerhub'
    }

    options {
        buildDiscarder(logRotator(numToKeepStr: '20'))
    }

    stages {
        stage('build') {
            steps {
                sh 'chmod +x gradlew'
                // Compiles, runs unit and integration tests, and builds the boot jar.
                // Integration tests start throwaway MySQL and Redis containers (Testcontainers),
                // so the agent needs Docker. Gradle downloads JDK 25 by itself.
                sh './gradlew clean build --no-daemon'
            }
            post {
                always {
                    junit testResults: '**/build/test-results/test/*.xml', allowEmptyResults: true
                }
            }
        }
        stage('buildDockerImage') {
            steps {
                script {
                    // Tag with the Jenkins build number and 'latest' (needs the Docker Pipeline plugin)
                    dockerImage = docker.build("${DOCKER_IMAGE_NAME}:${env.BUILD_NUMBER}")
                    dockerImage.tag('latest')
                }
            }
        }
        stage('pushDockerImage') {
            steps {
                script {
                    docker.withRegistry('https://registry.hub.docker.com', DOCKER_CRED_ID) {
                        dockerImage.push()
                        dockerImage.push('latest')
                    }
                }
            }
        }
        stage('deploy') {
            steps {
                // Redeploys the cluster with the :latest just pushed (deploy-minervafinanceapps' Jenkinsfile.stockpilot)
                build job: '/PMA/minerva-alpha-deployment', wait: false
            }
        }
    }
}
