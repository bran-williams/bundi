#version 330

in vec3 passPosition;
in vec4 passViewSpace;

out vec4 fragColor;

uniform vec3 viewPos;
uniform vec3 sunDirection;
uniform vec4 sunColor;
uniform vec4 skyColor;
uniform float sunPower;

uniform vec4 fogColor;
uniform float fogDensity;
uniform float fogHeightFactor;

//
vec4 computeFog(vec4 lightColor) {
    vec3 fogOrigin = viewPos;
    vec3 fogDirection = normalize(passPosition - fogOrigin);
    float fogDepth = distance(passPosition, fogOrigin);
    float fogAmount = fogHeightFactor * exp(-fogOrigin.y * fogDensity) *
                      (1.0 - exp(-fogDepth * fogDirection.y * fogDensity)) / fogDirection.y;
    return mix( lightColor, fogColor, fogAmount );
}


//
vec4 computeSun(vec3 lightDir, vec3 viewDir, vec4 lightColor, float dist) {
    float fogAmount = 1.0 - exp( -dist * fogDensity );
    float sunAmount = max( dot( viewDir, -lightDir ), 0.0 );
    vec4  fogColor  = mix(skyColor, sunColor, pow(sunAmount, sunPower) );
    return mix( lightColor, fogColor, fogAmount );
}

// plane based distance.
float computeDist(vec4 viewSpace) {
    return -(viewSpace.z);
}


void main() {
    vec3 viewDir  = normalize(viewPos - passPosition);

    // directional lights direction
    vec3 lightDir = normalize(-sunDirection);

    vec4 lightColor = vec4(0, 0, 0, 1.0);

    //distance
    float dist = computeDist(passViewSpace);

    fragColor = computeSun(lightDir, viewDir, lightColor, dist);
    fragColor = computeFog(fragColor);
}
