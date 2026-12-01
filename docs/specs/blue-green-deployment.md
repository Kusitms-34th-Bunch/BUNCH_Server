# 블루그린 앱 배포 계약

관련 이슈: #254. 선행 변경: #251 / #252.

## 범위와 유지 조건

기존 Compose의 `app`을 blue, 같은 서비스 설정을 상속하는 `app_green`을 green으로 사용한다.
선택 적용하는 overlay로 `Cloudflare Tunnel → nginx:8080 → 활성 슬롯`을 구성한다.
서버의 기존 `.env`, 프로젝트 이름, DB·Redis·볼륨·사전 마운트·도메인은 유지한다.
두 슬롯의 앱 이미지는 같은 `ghcr.io/kusitms-34th-bunch/bunch_server:latest`다.
태그를 pull해도 실행 중인 이전 컨테이너의 이미지 ID는 바뀌지 않는다.
실제 서버와 Cloudflare 최초 설정 적용은 별도 운영 작업이다.
앱 변경이 포함된 main push는 기존 SSH 인증으로 공용 latest를 pull한 뒤 운영 `~/prod`를 자동 전환한다.
dev push는 기존처럼 검증만 실행한다. 자동 초기화·Tunnel 변경·데이터 서비스 재생성은 하지 않는다.
CI는 해당 커밋의 `deploy/blue-green`만 archive로 전송하고 서버의 커밋별 releases 디렉터리에서 실행한다.
서버에 기존 `~/prod/compose.yaml`, `.env`, `.blue-green/active.conf`, `.blue-green/tunnel-ready`가 없으면 실패하며 단일 앱 재생성으로 우회하지 않는다.
CI의 임시 GHCR 인증은 pull과 deploy가 끝날 때까지 유지하고 종료 시 삭제한다.

## 정상·실패 동작

- 공개 응답의 `X-Bunch-Proxy: blue-green`과 모든 API 별칭 경로 확인 후 운영자가 tunnel-ready를 만든다.
  init은 이 파일을 자동 생성하지 않으며, 공개 경로 미전환 상태에서 CI가 이전 앱을 정지하지 않게 한다.
- 최초 init은 정상 응답하는 기존 app 앞에 Nginx만 기동한다. 앱과 데이터 서비스를 재생성하지 않는다.
  원래 app에 Docker HEALTHCHECK가 없으면 init·활성 검사·rollback에서만 관리 HTTP health와 API 응답을 직접 확인한다.
  app_green 또는 새 deploy 후보의 Docker HEALTHCHECK 누락은 여전히 실패다.
- deploy는 환경별 파일 잠금으로 직렬화한다. 활성 슬롯·프록시 응답을 확인한 뒤 비활성 슬롯만 pull/재생성한다.
- 후보의 Docker healthcheck와 앱 HTTP 응답을 확인한 뒤 활성 설정을 원자 교체하고 nginx -t / reload한다.
- 프록시 내부 health 응답의 슬롯 식별값을 확인한다. 실패하면 이전 설정으로 reload하고 후보를 보존한다.
- 정상 전환 뒤 35초 동안 프록시 health를 계속 확인하며 drain하고 이전 앱을 정지한다. Nginx worker 종료 상한은 30초다.
- rollback은 직전 컨테이너를 pull/재생성 없이 시작해 검사하고 같은 전환 절차를 사용한다.
  직전 컨테이너는 다음 deploy가 준비 슬롯을 교체하기 전까지만 복구할 수 있다.
  rollback은 기존 활성 슬롯의 정상 상태를 요구하지 않는다. 복구 전환 확인 뒤의 중단·health 실패는
  확인되지 않은 장애 슬롯으로 재전환하지 않고 복구 슬롯과 두 컨테이너를 보존하며 실패를 보고한다.
- SIGINT/SIGTERM은 가능한 경우 이전 설정을 복구한다. SIGKILL/전원 장애 이후에는 상태 확인과 수동 복구가 필요하다.
- DB·Redis 정지/재생성, 볼륨 삭제, DB 복구, 자동 스키마 downgrade를 실행하지 않는다.

## 한계와 선행 확인

- 두 JVM이 잠시 함께 실행될 CPU·메모리 여유와 DB connection pool 총량을 도입 전에 확인한다.
- Flyway 변경은 이전 앱과 새 앱이 동시에 사용할 수 있어야 한다. 삭제·이름 변경 등 비호환 마이그레이션은 분리한다.
- 앱 기동 시 비동기 작업도 실행될 수 있다. 기존 DB lease 경합과 외부 부작용을 릴리스 전에 확인한다.
- HTTP 요청은 drain 상한 내에서 완료되어야 한다. 더 긴 요청과 WebSocket은 종료될 수 있다.
- STOMP broker와 presence는 프로세스 메모리다. WebSocket 재연결 및 최신 snapshot 재조회가 필요하다.
  재연결 중 잠깐 서로 다른 슬롯을 쓰는 클라이언트 간 실시간 동기화까지 보장하지 않는다.
- 카나리·장기 양쪽 분산·서버 장애 대응·Nginx 자체 교체의 무중단은 범위 밖이다.

## 구현·검증 순서

1. 기존 서비스를 상속하는 overlay와 Nginx 설정을 추가한다.
2. init/deploy/rollback 스크립트에 health gate, 원자 설정 교체, 직렬화, 복구를 구현한다.
3. 실제 로컬 Nginx와 HTTP stub으로 연속 요청, 후보 실패, 왕복 전환과 rollback을 검증한다.
4. CI에서 배포 테스트와 설정 검증을 실행하고 최초 도입·복구 절차를 문서화한다.
5. main CI의 게시 성공 → 같은 커밋 자산 전송 → 임시 인증 → pull → 운영 전환을 연결하고
   실패 시 다음 단계가 실행되지 않음을 격리된 SSH/Docker stub으로 검증한다.

[Nginx reload](https://nginx.org/en/docs/control.html)와
[worker 종료 상한](https://nginx.org/en/docs/ngx_core_module.html#worker_shutdown_timeout)을 사용한다.
