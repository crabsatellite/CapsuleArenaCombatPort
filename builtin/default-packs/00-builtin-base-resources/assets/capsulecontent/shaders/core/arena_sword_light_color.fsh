#version 150
uniform vec4 ColorModulator;
uniform float AlphaRef;
in vec4 vertexColor;
out vec4 fragColor;
void main() {
    vec4 color = vertexColor * ColorModulator;
    if (color.a <= AlphaRef) discard;
    fragColor = color;
}
