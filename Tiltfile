# rules in kind, loaded by infra/Tiltfile when SERVICES includes rules.
load('../../infra/tilt/service_db.Tiltfile', 'service_db')

rest = service_db('rules', helm('chart', name='rules', namespace='shiftify-dev', values=['chart/values-dev.yaml']), events=False)
k8s_yaml(rest)

local_resource('rules-jar', 'bash ./gradlew bootJar && mkdir -p tilt-artifact && cp build/libs/rules-0.1.0-SNAPSHOT.jar tilt-artifact/rules.jar',
		       deps=['build.gradle.kts', 'settings.gradle.kts', 'gradle', 'gradlew', 'src/main'],
               labels=['rules'], allow_parallel=True)
docker_build('shiftify/rules', '.')

k8s_resource('rules', labels=['rules'],
             resource_deps=['rules-jar', 'rules-db-ready', 'availability', 'realm-shiftify-dev', 'gateway'],
             objects=['rules:httproute:shiftify-dev', 'rules-jwt:securitypolicy:shiftify-dev'])
