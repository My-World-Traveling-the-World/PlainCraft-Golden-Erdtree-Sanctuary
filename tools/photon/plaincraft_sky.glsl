// Overworld opaque pass, including Voxy. Heights are absolute, XZ origins are
// subtracted by the client before conversion to floats. Missing data has no effect.
#define PLAINCRAFT_SKY
uniform sampler2D plaincraftSkyField;
uniform sampler2D plaincraftCanopy;
uniform vec4 plaincraftFieldEye;
uniform vec4 plaincraftHorizonEye;
uniform vec4 plaincraftCanopyEye;
float pcSkyFloor = 0.0;

// Surface height, material and confidence. An invalid sample is not an opening.
vec3 pcColumn(vec2 p) {
    float edge = min(min(p.x, p.y), 256.0 - max(p.x, p.y));
    if (edge <= 0.0) return vec3(0.0);
    vec4 raw = texelFetch(plaincraftSkyField, ivec2(p * 0.5), 0);
    float top = dot(round(raw.rg * 255.0), vec2(1.0, 256.0)) - 64.0;
    return vec3(top, raw.b, raw.a * smoothstep(0.0, 12.0, edge));
}

float pcOpening(vec2 p, float y) {
    vec3 c = pcColumn(p);
    return c.z * (1.0 - smoothstep(y + 2.0, y + 8.0, c.x));
}

// The height field only stores the top of the voxel column. A hanging crown
// can be a kilometre above the receiver, so use its two actual bands below.
bool pcHighBand(vec3 scene, float top) {
    if (plaincraftCanopyEye.w < 0.5 || top < 512.0) return false;
    vec2 xz = scene.xz + plaincraftCanopyEye.xz;
    if (max(abs(xz.x), abs(xz.y)) >= 2046.0) return false;
    vec2 cover = textureLod(plaincraftCanopy, xz / 4096.0 + 0.5, 0.0).ba;
    return max(cover.x, cover.y) > 0.0;
}

float pcSunBlock(vec3 scene) {
    vec3 at = scene + plaincraftFieldEye.xyz;
    vec3 c = pcColumn(at.xz);
    if (pcHighBand(scene, c.x)) return 0.0;
    float opacity = c.y > 0.75 ? 0.68 : 0.32;
    return opacity * c.z * smoothstep(1.5, 6.0, c.x - at.y);
}

// The lower 256 rows carry Voxy's already resident 8 m cells. A soft height
// threshold absorbs the full cell rounding error and avoids self-shadowing.
float pcHorizonBlock(vec3 scene) {
    vec3 at = scene + plaincraftHorizonEye.xyz;
    float edge = min(min(at.x, at.z), 2048.0 - max(at.x, at.z));
    if (edge <= 0.0) return 0.0;
    ivec2 pixel = ivec2(at.xz * 0.125) + ivec2(0, 128);
    vec4 raw = texelFetch(plaincraftSkyField, pixel, 0);
    float top = dot(round(raw.rg * 255.0), vec2(1.0, 256.0)) - 64.0;
    if (raw.a == 0.0 || pcHighBand(scene, top)) return 0.0;
    float opacity = raw.b > 0.75 ? 0.64 : 0.29;
    return opacity * raw.a * smoothstep(0.0, 96.0, edge) * smoothstep(10.0, 24.0, top - at.y);
}

// Project the two altitude bands separately. Do not wrap at the map boundary.
float pcHighShadow(vec3 p, float h, bool upper) {
    vec2 xz = p.xz + sun_dir.xz * ((h - p.y) / max(0.02, sun_dir.y));
    if (max(abs(xz.x), abs(xz.y)) >= 2046.0) return 0.0;
    vec2 coverage = textureLod(plaincraftCanopy, xz / 4096.0 + 0.5, 0.0).ba;
    return upper ? coverage.y : coverage.x;
}

// x is a minimum indirect sky weight. y attenuates distant direct sunlight.
// Neither changes the lightmap, block light, nor the near shadow map.
vec2 pcShelter(vec3 scene, float sky, float ao, float up) {
    float day = smoothstep(0.01, 0.20, sun_dir.y);
    if (day <= 0.0) return vec2(0.0);
    float bounce = 0.0;
    float shade = 0.0;
    float closeRoof = 0.0;
    vec3 p = scene + plaincraftFieldEye.xyz;
    bool ready = all(equal(textureSize(plaincraftSkyField, 0), ivec2(256, 384)));
    if (plaincraftFieldEye.w > 0.5 && ready) {
        vec3 local = pcColumn(p.xz);
        float clearance = local.x - p.y;
        if (local.z > 0.0) {
            bool lowRoof = local.y > 0.75 && local.y < 0.95;
            closeRoof = float(lowRoof && abs(p.y - plaincraftFieldEye.y) < 6.0);
            if (local.y > 0.75 && clearance > 1.0 && clearance < 9.0) closeRoof = 1.0;
            // Only open-sided covered ground can receive a little extra diffuse sky.
            // Require some real sky access under solid platforms and overhangs.
            if (sky < 0.5 && clearance > 2.0 && closeRoof < 0.5) {
                bool leaves = local.y > 0.25 && local.y < 0.75;
                float openSides = 0.25 * (
                    pcOpening(p.xz + vec2(5.0, 0.0), p.y) + pcOpening(p.xz - vec2(5.0, 0.0), p.y) +
                    pcOpening(p.xz + vec2(0.0, 5.0), p.y) + pcOpening(p.xz - vec2(0.0, 5.0), p.y));
                float access = smoothstep(0.01, 0.20, sky);
                float scatter = leaves ? 0.15 * max(access * 0.62, openSides)
                                       : 0.12 * access * openSides;
                bounce = local.z * scatter * smoothstep(2.0, 7.0, clearance);
            }
            // Low-frequency visibility for off-screen mountain slopes, trees and roofs.
            if (sky > 0.05 && dot(scene, scene) > 24.0 * 24.0) {
                shade = max(pcSunBlock(scene + sun_dir * 12.0),
                        max(pcSunBlock(scene + sun_dir * 36.0), pcSunBlock(scene + sun_dir * 68.0)));
                shade *= local.z * smoothstep(24.0, 38.0, length(scene));
            }
        }
    }

    if (plaincraftHorizonEye.w > 0.5 && ready && sky > 0.05 && dot(scene, scene) > 40.0 * 40.0) {
        float horizon = max(pcHorizonBlock(scene + sun_dir * 48.0), pcHorizonBlock(scene + sun_dir * 96.0));
        horizon = max(horizon, pcHorizonBlock(scene + sun_dir * 176.0));
        horizon = max(horizon, pcHorizonBlock(scene + sun_dir * 320.0));
        horizon = max(horizon, pcHorizonBlock(scene + sun_dir * 544.0));
        shade = max(shade, horizon * smoothstep(40.0, 72.0, length(scene)));
    }

    vec3 tree = scene + plaincraftCanopyEye.xyz;
    if (plaincraftCanopyEye.w > 0.5 && max(abs(tree.x), abs(tree.z)) < 2046.0 &&
            tree.y < 268.0 && textureSize(plaincraftCanopy, 0).x == 1024) {
        vec2 uv = tree.xz / 4096.0 + 0.5;
        vec2 base = texelFetch(plaincraftCanopy, ivec2(uv * 1024.0), 0).rg;
        float ground = round(base.r * 255.0);
        if (ground > 0.0 && ground < 255.0) {
            float dy = tree.y - ground;
            float surface = smoothstep(-1.5, 0.5, dy) * (1.0 - smoothstep(5.0, 12.0, dy));
            float openGround = (1.0 - closeRoof) * surface * base.g;
            bounce = max(bounce, 0.22 * openGround);
            if (sky > 0.05 && surface > 0.0) {
                float lower = pcHighShadow(tree, 960.0, false);
                float upper = pcHighShadow(tree, 1344.0, true);
                shade = max(shade, surface * (1.0 - (1.0 - 0.52 * lower) * (1.0 - 0.40 * upper)));
            }
        }
    }
    bounce *= smoothstep(0.1, 0.8, ao) * (0.35 + 0.65 * up);
    return vec2(bounce, shade) * day;
}
