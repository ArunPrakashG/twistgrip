/// The bike's Metal programs. They do the same sums as Android's OpenGL ones (`BikeShaders.kt`), so both apps show the
/// same bike. Kept as text and built on the phone the first time the bike is drawn, as Android does: a build needs no
/// Metal tools, and the two can be read side by side.
enum BikeShaders {
    static let source = """
    #include <metal_stdlib>
    using namespace metal;

    struct Corner { packed_short3 place; uchar material; uchar shade; packed_char3 facing; char spare; };
    /// What `BikeRenderer.Shared` is.
    struct Shared {
        float4x4 view;
        float4 eye;       // w: how far up the page's fade reaches
        float4 yaw;       // cos and sin, then the lit part's zone and how brightly
        float4 stripe;    // w: which stripe
        float4 fuel;      // w: its height
        float4 frame;     // the height in pixels, then 1 for the rings
    };
    /// What `BikeRenderer.Pass` is. mode: 0 the bike, 1 the fuel, 2 the tank as glass, 3 the clear lenses, 4 the zones.
    struct Pass { float4 origin; float4 mode; };

    struct Point {
        float4 at [[position, invariant]];
        float3 p; float3 n; float ao;
        float4 a [[flat]]; float4 b [[flat]];
    };

    /// a: each material's colour and metal. b: its roughness, glow and zone.
    vertex Point bikeCorner(uint i [[vertex_id]], const device Corner* corners [[buffer(0)]], constant Shared& u [[buffer(1)]],
                            constant Pass& pass [[buffer(2)]], constant float4* a [[buffer(3)]], constant float4* b [[buffer(4)]]) {
        Corner c = corners[i];
        Point o;
        o.p = float3(short3(c.place)) / 28000. + pass.origin.xyz;
        o.n = max(float3(char3(c.facing)) / 127., -1.);
        o.ao = float(c.shade) / 255.;
        o.a = a[c.material]; o.b = b[c.material];
        o.at = u.view * float4(o.p, 1.);
        return o;
    }

    static float box(float3 d, float3 c, float3 r, float s, float w) {
        float x = dot(d, r), z = dot(d, normalize(cross(c, r))), f = dot(d, c);
        float2 q = abs(float2(x, z)) - float2(s, .16);
        return (1. - smoothstep(-w, w, max(q.x, q.y))) * step(0., f);
    }
    /// The room's lights are neutral greys, so that paint keeps its colour.
    static float3 env(float3 d, float r) {
        float w = mix(.03, .55, r), k = 1. / (1. + 1.6 * r);
        float3 c = mix(float3(.030, .032, .038), float3(.16, .17, .20), smoothstep(-.35, .9, d.z));
        c += smoothstep(.80 - w, .86 + w * .5, d.z) * float3(1.55, 1.58, 1.65) * k;
        c += box(d, normalize(float3(-.75, -.45, .42)), normalize(float3(.51, -.86, 0.)), .55, w) * float3(2.0, 2.0, 2.05) * k;
        c += box(d, normalize(float3(.86, -.20, .32)), normalize(float3(.23, .97, 0.)), .40, w) * float3(.85, .90, 1.02) * k;
        c += box(d, normalize(float3(-.3, .9, .25)), normalize(float3(.95, .32, 0.)), .7, w) * float3(.62, .64, .68) * k;
        return c;
    }
    static float3 irr(float3 n) {
        float3 c = mix(float3(.17, .175, .19), float3(.50, .51, .54), n.z * .5 + .5);
        c += max(0., dot(n, normalize(float3(-.55, -.65, .52)))) * float3(.62, .61, .60);
        c += max(0., dot(n, normalize(float3(.8, -.45, .4)))) * float3(.38, .41, .47);
        c += max(0., dot(n, normalize(float3(-.2, .9, .3)))) * float3(.15, .155, .17);
        return c;
    }
    /// 1 inside `edge`, 0 outside it, soft over `e` on both sides.
    static float inside(float edge, float e, float v) { return 1. - smoothstep(edge - e, edge + e, v); }

    fragment float4 bikePixel(Point in [[stage_in]], constant Shared& u [[buffer(1)]], constant Pass& pass [[buffer(2)]],
                              texture2d<float> decals [[texture(0)]]) {
        constexpr sampler smooth(filter::linear, mip_filter::linear, address::clamp_to_edge);
        int mode = int(pass.mode.x + .5), zone = int(in.b.z + .5);
        // Read before anything returns or is discarded, as their size on the screen comes from the pixels beside this one.
        float e = fwidth(in.p.y) * .75 + .0002;
        float4 r = zone == 9 ? float4(-.83, .66, .43, .28) : float4(-.19, .73, .61, .26);
        float2 q = (in.p.xz - r.xy) / r.zw;
        bool right = in.p.y < 0.;
        if (!right) q.x = 1. - q.x;
        float2 uv = zone == 9 ? float2((right ? 0. : .5) + q.x * .5, (872. + (1. - q.y) * 334.) / 1400.)
                              : float2(q.x, ((right ? 0. : 436.) + (1. - q.y) * 436.) / 1400.);
        float4 t = decals.sample(smooth, uv);
        if (mode == 4) return float4(float(zone) * 10. / 255., 0., 0., 1.);

        float fade = clamp((u.frame.x - in.at.y) / u.eye.w, 0., 1.);
        float3 V = normalize(u.eye.xyz - in.p), N = normalize(in.n);
        bool back = dot(N, V) < 0.;
        if (mode == 1) {
            if (in.p.z > u.fuel.w) discard_fragment();
            float3 c = u.fuel.xyz;
            float g = smoothstep(.76, max(u.fuel.w, .7601), in.p.z);
            c = back ? c * 1.05 : c * mix(.30, .78, g);
            return float4(pow(c, 1. / 2.2), 1.) * fade;
        }
        if (back) N = -N;
        float3 base = in.a.rgb;
        float metal = in.a.a, rough = in.b.x;
        int stripe = int(u.stripe.w + .5);
        if (stripe > 0 && ((zone >= 1 && zone <= 4) || zone == 9)) {
            float y = in.p.y, a = abs(y), s = 0.;
            if (stripe == 1) s = inside(.040, e, a);
            if (stripe == 2) s = inside(.048, e, a) * (1. - inside(.013, e, a));
            if (stripe == 3) { float k = y + .075; s = inside(.030, e, abs(k)) + inside(.006, e, abs(k - .046)); }
            base = mix(base, u.stripe.xyz, clamp(s, 0., 1.));
        }
        if ((zone == 1 || zone == 2 || zone == 9) && all(q > .002) && all(q < .998)) {
            float k = smoothstep(.10, .34, abs(N.y));
            base = base * (1. - t.a * k) + pow(t.rgb / max(t.a, .001), 2.2) * t.a * k;
        }
        float2 w = u.yaw.xy;
        float3 n = float3(w.x * N.x + w.y * N.y, -w.y * N.x + w.x * N.y, N.z);
        float3 v = float3(w.x * V.x + w.y * V.y, -w.y * V.x + w.x * V.y, V.z);
        float nv = max(dot(n, v), 0.), ao = in.ao * in.ao * .6 + in.ao * .4, edge = clamp(1. - nv, 0., 1.);
        float3 F0 = mix(float3(.04), base, metal), F = F0 + (max(float3(1. - rough), F0) - F0) * pow(edge, 5.);
        float3 c = base * (1. - metal) * irr(n) * ao * .82 + env(reflect(-v, n), rough) * F * mix(1., ao, .75) * 1.15;
        c += base * in.b.y * .9;
        c += float3(.135, .14, .15) * pow(edge, 3.) * (.35 + .65 * max(0., n.z + .4)) * ao;
        if (zone > 0 && float(zone) == u.yaw.z) c += (float3(.63, .95, .05) * (.12 + .8 * pow(edge, 2.))) * u.yaw.w;
        c += base * (1. - metal) * max(0., .05 - dot(base, float3(.33))) * 9. * ao * irr(n);
        c *= 1.16;
        c = (c * (2.51 * c + .03)) / (c * (2.43 * c + .59) + .14);
        c = pow(clamp(c, 0., 1.), 1. / 2.2);
        if (mode == 2) {
            float alpha = pass.mode.y, a = mix(1., clamp(.10 + .95 * pow(edge, 2.2), 0., .95), alpha);
            return float4(c * a + float3(.10, .11, .12) * alpha * .35 * a, a) * fade;
        }
        if (mode == 3) { float a = .10 + .6 * pow(edge, 3.); return float4(float3(.9, .95, 1.) * a * .6, a * .5) * fade; }
        return float4(c, 1.) * fade;
    }

    struct Floor { float4 at [[position]]; float2 q; };
    vertex Floor floorCorner(uint i [[vertex_id]], constant Shared& u [[buffer(1)]]) {
        Floor o;
        o.q = (float2(float(i & 1), float(i >> 1)) * 2. - 1.) * 2.6;
        o.at = u.view * float4(o.q, 0., 1.);
        return o;
    }
    static float blot(float2 p, float2 r) { return exp(-dot(p / r, p / r)); }
    /// The bike's soft shadow, the contact under each wheel, and two rings.
    fragment float4 floorPixel(Floor in [[stage_in]], constant Shared& u [[buffer(1)]]) {
        float2 q = in.q;
        float s = .62 * blot(q, float2(.80, .20)) + .8 * blot(q - float2(.679, 0.), float2(.15, .07)) + .8 * blot(q + float2(.679, 0.), float2(.15, .09));
        s = min(s, .92);
        float d = length(q), w = fwidth(d) * 1.3, ring = u.frame.y;
        float g = (1. - smoothstep(0., w, abs(d - 1.22))) * .34 + (1. - smoothstep(0., w, abs(d - 1.62))) * .16;
        float p = exp(-d * d * .75) * .10;
        float3 c = float3(.80, .97, .25) * (g + p * .5) * ring;
        float a = max(s, (g + p) * ring * .8);
        return float4(c * (1. - s), a) * clamp((u.frame.x - in.at.y) / u.eye.w, 0., 1.);
    }
    """
}
