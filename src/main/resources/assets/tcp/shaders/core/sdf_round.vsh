#version 150

// 顶点属性名必须与 VertexFormat 里注册的元素名逐字一致 —— 顶点格式正是靠这些名字
// 把属性绑到 shader 上的（见 VertexFormat.getAttributeNames）。
// 本格式：Position + Color + UV0 + UV1 + UV2，全部是原版元素，因此 BufferBuilder
// 的标准写入方法就够用，不需要自定义 GENERIC 元素。
in vec3 Position;   // 形状局部坐标（GUI 像素，原点在形状中心）
in vec4 Color;      // 顶点色：横向/对角渐变靠光栅化插值，不占额外属性
in vec2 UV0;        // (halfWidth, halfHeight)
in vec2 UV1;        // x = 流光相位×1000，y = 流光强度×1000
in vec2 UV2;        // x = radius×8，y = mode×4096 + stroke×16

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;

out vec4 vColor;
out vec2 vLocal;
out vec2 vHalf;
out vec2 vAux;
out vec2 vPack;

void main() {
    vColor = Color;
    vLocal = Position.xy;
    vHalf = UV0;
    vAux = UV1;
    vPack = UV2;
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
}
