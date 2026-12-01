# 기존 서버에 블루그린 배포 적용

[배포 계약](../../docs/specs/blue-green-deployment.md), 이슈 #254.
기존 `app`이 blue, 같은 설정을 상속한 `app_green`이 green이다.
`Cloudflare Tunnel → nginx:8080 → 활성 앱:8080`으로 동작한다.
기존 서버의 `.env`, Compose 프로젝트 이름, DB·Redis·볼륨·도메인을 유지한다.

## 최초 도입 (환경마다 한 번)

1. 기존 `app`의 관리 health와 API 응답이 정상인지 확인한다. Docker HEALTHCHECK가 아직 없는
   원래 blue 앱은 최초 init·활성 검사·rollback에서만 직접 HTTP health로 확인한다. 새 배포 후보는 Docker healthy가 필수다.
   Python 3, Docker Compose v2가 필요하다. 앱 이미지에는 curl이 있어야 한다.
   CI는 기존 SSH Secrets와 임시 GHCR 인증을 그대로 사용한다. 운영 서버의 `.env` 키나
   영구 Docker 로그인 설정을 추가하지 않는다. 수동 deploy를 실행할 때만 해당 세션에 GHCR 읽기 인증이 필요하다.
   두 JVM의 최대 heap·DB pool과 기존 DB·Redis·모니터링을 함께 실행할 메모리 여유를 확인한다.
   Flyway 변경은 실행 중인 이전 앱과 호환되어야 한다. 메모리가 부족하면 도입을 보류한다.
2. 검증한 이 디렉터리를 서버의 별도 고정 경로에 복사한다. 아래는 `~/bunch-deploy/blue-green`의 예다.
   기존 서버 `compose.yaml`이나 `.env`를 저장소 예제로 덮어쓰지 않는다.
   스크립트는 대상 디렉터리의 실제 `compose.yaml`에서 `app`을 상속한다.
   `app`이 기본 네트워크에서 `app:8080`·`app:8081`로 접근 가능해야 한다.
   현재 `app`에는 명시적 `container_name`·고정 IP·호스트 ports가 없다. 서버에 별도 지정했다면
   green 상속 시 충돌하므로 적용 전에 검토한다. .env의 기존 APP_IMAGE는 변경하지 않는다.
3. 기존 환경 디렉터리에서 init을 실행한다. 예를 들어 운영은 다음과 같다.

   ```bash
   cd ~/prod
   python3 ~/bunch-deploy/blue-green/deploy.py init
   ```

   init은 현재 앱을 교체하지 않고 Nginx만 시작한다. `.blue-green/`은 환경별 로컬 상태이며
   버전 관리·다른 환경 복사·파일 동기화의 삭제 대상에서 제외한다.
   init 실패 후에는 기존 앱/Tunnel을 유지한 채 원인을 수정하고 Nginx 상태를 확인한다.
   이미 active.conf가 있으면 중복 init을 거부한다. 최초 앱이 아직 활성이고 Tunnel을 바꾸기 전이라면
   실패 원인 수정 후 `docker compose ... up -d --no-deps nginx`와 내부 health를 확인해 이어간다.
4. Cloudflare Tunnel의 해당 API hostname Service만 `http://app:8080`에서
   **`http://nginx:8080`**으로 바꾸고 실제 API·업로드·WebSocket 재연결을 확인한다.
   같은 `app`을 가리키는 기존 별칭 API hostname도 함께 전환한다. 이전 앱이 정지된 뒤 별칭만 구 경로에 남으면 실패한다.
   DNS·hostname·Grafana 대상·Tunnel token은 바꾸지 않는다. `8081`은 공개하지 않는다.
   이 설정 변경을 스크립트나 CI가 실행하지 않는다. 최초 도입 시 기존 Tunnel 연결은 별도 확인해야 한다.
   공개 API 응답의 `X-Bunch-Proxy: blue-green` 헤더로 Nginx 경유를 확인한다(401도 정상 기동 응답이다).
   운영 API와 기존 별칭을 모두 확인한 뒤에만 운영 서버에서 아래 파일을 만든다.

   ```bash
   touch ~/prod/.blue-green/tunnel-ready
   ```

   이 파일이 없으면 CI는 자동 전환하지 않는다. init만 완료한 상태에서 Tunnel이 여전히 app을 가리킬 때
   이전 앱을 정지해 공개 API가 끊기는 일을 방지한다. 경로를 app으로 되돌리면 이 파일도 제거한다.
5. 운영 모니터링이 있는 환경만 다음 명령으로 Prometheus·Alloy 마운트를 교체한다.
   기존 모니터링 이미지·데이터 볼륨과 설정은 상속하고, 활성 슬롯의 메트릭과 양쪽 앱 로그를 수집한다.

   ```bash
   export BLUE_GREEN_BASE="$PWD/compose.yaml"
   export BLUE_GREEN_ASSETS="$HOME/bunch-deploy/blue-green"
   export BLUE_GREEN_STATE="$PWD/.blue-green"
   docker compose -f "$BLUE_GREEN_BASE" -f "$BLUE_GREEN_ASSETS/compose.yaml" \
     -f "$BLUE_GREEN_ASSETS/monitoring.compose.yaml" up -d --no-deps prometheus alloy
   ```

   스크립트는 기존 Compose에 prometheus·alloy가 모두 있는 경우에만 모니터링 overlay를 함께 읽는다.
   모니터링 없는 개발 환경에서는 위 명령을 실행하지 않는다. 운영 Alloy의 기존 project=bunch 필터를 유지한다.
   활성 슬롯 메트릭과 두 슬롯의 앱 로그가 수집되는지 실제 대시보드로 확인한다.

## 이후 자동 배포

앱 변경이 포함된 **main push**가 성공하면 아래 순서가 자동 실행된다.

1. 검증한 공용 `latest` 이미지를 GHCR에 게시한다.
2. 같은 Git 커밋의 `deploy/blue-green` 추적 파일만 archive로 서버에 전송한다.
3. 기존 SSH Secrets로 접속해 `~/bunch-deploy/releases/<commit>/deploy/blue-green`에 풀고,
   임시 GHCR 인증 세션에서 latest pull → `deploy.py deploy --directory ~/prod`를 실행한다.
4. 후보 health·Nginx 전환·drain이 완료돼야 CI가 성공한다. 전송·로그인·pull·전환 실패는 CI에 그대로 전파된다.
   종료 시 임시 GHCR 로그인 디렉터리와 업로드 archive를 삭제한다.

기존 `~/prod/compose.yaml`, `.env`, `.blue-green/active.conf`와 공개 경로 확인 파일 `.blue-green/tunnel-ready`가 없으면 실패한다.
자동 init, 단일 앱 재생성 우회, Cloudflare 대상 변경은 하지 않는다. **첫 main 릴리스 전에 위 최초 도입 절차를 완료한다.**
`dev` push는 기존처럼 빌드·검증만 하며, 개발 환경에 자동 배포하지 않는다.
개발/운영 태그를 나누거나 서버 환경 파일을 바꿀 필요가 없다.

커밋별 배포 파일은 복구·실행 중 bind mount를 위해 남긴다. 실행 중인 Nginx/모니터링이 참조하는
기존 배포 디렉터리나 release를 지우지 않는다. CI는 Nginx·모니터링 컨테이너를 재생성하지 않는다.
해당 정적 설정 변경은 별도 운영 적용·검증이 필요하며 자동 앱 배포로 반영됐다고 간주하지 않는다.

수동 실행이 필요한 경우에는 GHCR 읽기 인증이 유효한 세션에서 다음 명령을 사용한다.

```bash
cd ~/prod # 개발은 기존 개발 환경 디렉터리
python3 ~/bunch-deploy/blue-green/deploy.py deploy
```

비활성 슬롯만 최신 이미지를 pull하고 `--no-deps`로 재생성한다. Docker healthy(기본 대기 180초)와
앱 API 포트 응답을 검사한다. API `/`의 200/401/403/404를 기동 확인으로 취급하며
로그인·사진 업로드 같은 업무 기능 성공까지 증명하지는 않는다. 실제 공개 도메인에서도 확인한다.
Nginx 설정을 원자 교체하고 `nginx -t`·reload 후 내부 health의 슬롯 식별값을 확인한다.
35초 drain 중에도 새 슬롯의 프록시 health를 확인한 뒤 이전 앱만 정지하며 컨테이너·이전 이미지 ID는 남긴다.
Docker stop 유예는 45초다. 배포 스크립트는 DB·Redis·Tunnel을 정지하거나 볼륨을 삭제하지 않는다.

초기화 이후 **서비스 미지정 `docker compose up -d`와 단일 `app` 재생성 명령을 사용하지 않는다.**
전체 up은 정지해 둔 슬롯까지 다시 시작할 수 있다. Nginx 자체 변경은 별도 운영 작업이다.
상태 파일을 Git 복사본으로 덮어쓰거나 활성 앱 컨테이너를 수동 재생성하지 않는다.

## 실패와 복구

- 후보 pull·기동·health 실패: 활성 슬롯과 프록시는 유지한다. 실패한 후보를 정지하고 명령은 실패한다.
- 설정 검사·reload·전환 확인 실패: 이전 설정으로 reload한다. 두 컨테이너를 남기므로 로그를 확인한다.
  복구 검증도 실패하면 자동 조치를 멈춘다. 앱을 삭제하지 말고 활성 설정·Nginx 로그·두 앱의 health부터 확인한다.
- drain 중 health 실패나 정상 종료 신호: 이전 슬롯으로 복구한다. 두 앱을 남기므로 다음 배포는 후보 재사용 전 추가 drain을 기다린다.
- SIGKILL·호스트 장애 등은 자동 복구를 보장하지 않는다. active.conf와 실제 프록시 응답이 일치하는지 확인한다.
- 이전 버전으로 되돌리려면 다음 명령을 사용한다. 현재 활성 앱이 unhealthy·종료된 경우에도 이전 컨테이너를 start해 복구한다. 변경된 latest로 재생성하지 않는다.
  rollback에서 복구 슬롯의 전환을 확인한 이후 중단·health 실패가 발생하면, 정상 여부가 확인되지 않은 장애 슬롯으로
  다시 되돌리지 않고 복구 슬롯과 두 컨테이너를 보존하며 실패를 보고한다. 상태를 확인한 뒤 후속 조치한다.

  ```bash
  python3 ~/bunch-deploy/blue-green/deploy.py rollback
  ```

  **다음 deploy가 준비 슬롯을 교체하기 전까지만** 직전 컨테이너로 복구할 수 있다.
  이미지 복구는 Flyway를 되돌리지 않는다. 비호환 스키마가 적용됐다면 이 명령으로 안전하게 복구할 수 없다.
  `.blue-green/active.conf`와 lock은 상태 관리 파일이므로 실행 중에 삭제하지 않는다.

## 무중단 보장 범위

Nginx reload는 기존 HTTP 요청을 처리할 시간을 주며, 이 설정의 worker 종료 상한은 30초다.
더 긴 요청과 WebSocket은 종료될 수 있다. WebSocket은 재연결 후 최신 snapshot을 다시 읽어야 한다.
현재 STOMP broker·presence가 인메모리이므로 양쪽에 연결된 클라이언트의 순간적인 동기화 공백은 남는다.
카나리와 장기 분산은 구현하지 않는다. 기존 비동기 작업은 DB lease로 claim하지만,
외부 API 부작용과 lease 만료 후 재실행 가능성은 릴리스 시 확인한다.
서버 자체 장애·DB 장애·Nginx 컨테이너 교체의 무중단까지 제공하는 구성은 아니다.

## 로컬 검증

```bash
python3 -m unittest discover -s deploy/blue-green -p test_deploy.py -v
python3 deploy/blue-green/smoke_test.py
```

실제 Nginx와 격리된 HTTP stub을 사용한다. 운영 데이터·Tunnel·Cloudflare API를 사용하지 않는다.

## 새 인스턴스와 수평 확장

현재는 단일 서버의 두 앱 슬롯을 교체하는 구성이다. Git clone만으로 여러 서버가 같은 서비스로 동작하지 않는다.
다음 단계의 목표는 `clone + 비밀값 주입 + bootstrap 명령 한 번`이다.

| 항목 | 현재 | 다음 단계 |
| --- | --- | --- |
| 서버 준비 | 기존 Docker/Compose/Python과 서버 파일 전제 | 설치·비밀값 주입·네트워크 등록 자동화 |
| DB·Redis | 같은 호스트의 데이터 서비스·로컬 볼륨 | 앱 인스턴스들은 공용 DB·Redis에 연결, 데이터 서비스를 복제 기동하지 않음 |
| 실시간 협업 | STOMP·presence·구독 상태가 프로세스 메모리 | 인스턴스 간 이벤트 전달과 presence 공유 설계·검증 |
| 진입점·배포 | 한 호스트 Nginx와 로컬 배포 잠금 | 여러 호스트로 트래픽 분산·장애 제외·순차 배포 |
| 이미지·세션·작업 | R2·Redis와 DB lease 기반 claim | 다중 인스턴스의 부하·재시도·외부 부작용 검증 |

우선 이 저장소의 `deploy/`를 기준으로 서버 준비와 앱/데이터 실행 경계를 정리하는 편을 권장한다.
여러 서비스가 인프라를 공유하거나 인프라 권한·릴리스 주기가 분리되면 별도 ops 저장소로 옮긴다.
저장소 분리 자체가 상태 공유나 트래픽 분산을 해결하지는 않는다.
GitOps는 Git에 선언한 상태를 에이전트가 자동 pull하고 지속적으로 맞추는 운영 방식이다.
현재 CI가 SSH로 push해 배포하는 흐름은 그 의미의 GitOps controller 구성은 아니다.
참고: [OpenGitOps 원칙](https://opengitops.dev/),
[Spring 인메모리 simple broker](https://docs.spring.io/spring-framework/reference/web/websocket/stomp/handle-simple-broker.html).
