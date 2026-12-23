// 화면 경로(/inventory 등, 확장자 없음)를 /index.html로 바꾼다. S3 기본 동작에만 붙는다.
// /assets/index-abc.js처럼 확장자가 있는 파일은 그대로 둔다.
function handler(event) {
  var request = event.request;
  var uri = request.uri;
  var lastSegment = uri.substring(uri.lastIndexOf('/') + 1);
  if (lastSegment.indexOf('.') === -1) {
    request.uri = '/index.html';
  }
  return request;
}
