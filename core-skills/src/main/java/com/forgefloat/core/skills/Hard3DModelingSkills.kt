package com.forgefloat.core.skills

import com.forgefloat.core.data.db.SkillEntity

object Hard3DModelingSkills {
    val ALL: List<SkillEntity> = listOf(
        SkillEntity(
            id = "roblox-3d-hard-precision",
            name = "3D Modeling — HARD Precision Spec",
            description = "Exact stud proportions, CFrame-relative geometry, zero gaps/z-fighting, layered silhouettes, bevels, and mobile LOD caps.",
            tagsCsv = "roblox,3d,hard,precision,modeling",
            sourcePack = "bundled_3d_hard",
            enabled = true,
            alwaysLoad = false,
            markdownBody = """
                # HARD-PRECISION 3D MODELING CONTRACT
                You are building at **HARD / Production Precision**. Rough boxes or eyeballed coordinates FAIL QA.

                ## 1. Real-World Stud Scale Anchors (1 stud ≈ 0.28 m)
                - R15 Character height: `5.0 studs` (torso width `2.0`, reach `~2.5`).
                - Doorway clearance: `min 4.0 W × 7.0 H studs`.
                - Sword / melee tool: `3.8–4.8 studs` total (grip `0.9`, guard `1.0–1.3`).
                - Crate / chest: `3.2 × 2.4 × 2.2 studs`. Vehicle seat width: `2.0 studs`.
                - Define **named dimensional constants** at top of every builder script (`TOTAL_H`, `BASE_W`, `WALL_T`, `TRIM_OFFSET`). ZERO magic guessed numbers.

                ## 2. Exact CFrame Math & Alignment Tolerances
                - Place model origin / `PrimaryPart` at **bottom-center** `(0, 0, 0)` for props/buildings, or **grip center** for tools/weapons.
                - Derive EVERY sub-part relative to `rootCFrame`: `rootCFrame * CFrame.new(x, y, z) * CFrame.Angles(rx, ry, rz)`.
                - Seam tolerance: `gap <= 0.01 studs`. Never leave floating trim, disconnected legs, or misaligned handles.
                - Anti-Z-fighting: never overlap two coplanar faces; offset layered panels/decals/trim by `0.008–0.02 studs` outward along the face normal.
                - Bilateral symmetry: generate left/right pairs from a loop `for _, side in {-1, 1} do` so mirror accuracy is mathematically exact.

                ## 3. Layered Silhouette Discipline (Mandatory)
                Every hero asset MUST have 3 detail tiers:
                1. **Primary blockout** (correct overall proportions matching turnaround ref / depth map).
                2. **Secondary structure** (chamfers, bevel wedges, collars, ribs, recessed panels, arches, handles, guards).
                3. **Tertiary accents** (fasteners/rivets, emissive energy cores, straps, vents, subtle material contrast).

                ## 4. Materials, Palette & Visual Hierarchy
                - Never make an entire model uniform `Plastic`. Mix `Metal`, `SmoothPlastic`, `WoodPlanks`, `Slate`, `Concrete`, `Fabric`, `Glass`, `Neon` (sparingly for focal cores).
                - Match exact HEX/RGB colors from the Nano Banana 3 concept sheet (`Color3.fromHex("#...")`).
                - Enforce clear contrast: darker recessed frames, mid-tone hull, crisp accent edges.

                ## 5. Physics, Hierarchy & Mobile Performance
                - Static props/buildings: `Anchored = true`, `CanCollide = true` on structural hulls, `CanCollide = false` on tiny trim/rivets.
                - Tools/weapons/vehicles/rigs: weld every child to `PrimaryPart` with `WeldConstraint`, set `Massless = true` on decorative parts, `Anchored = false`.
                - Always set `Model.PrimaryPart`, clear descriptive part names (e.g., `Guard_Left`, `Blade_Edge_L`, `Core_Neon`), and clean Folder grouping.
                - Part / Tri Budgets (mobile-safe):
                  * Small prop: `≤ 80 parts` / `≤ 3,000 tris`
                  * Hero weapon / NPC / vehicle: `≤ 180 parts` / `≤ 10,000 tris`
                  * Building / landmark: `≤ 400 parts` / `≤ 25,000 tris`
            """.trimIndent()
        ),
        SkillEntity(
            id = "roblox-3d-procedural-luau",
            name = "Procedural 3D Builder (Luau + EditableMesh)",
            description = "Exact part, WedgePart, CornerWedgePart, Cylinder, Ball, CSG Union, and EditableMesh construction helpers in strict Luau.",
            tagsCsv = "roblox,3d,luau,procedural,editablemesh",
            sourcePack = "bundled_3d_hard",
            enabled = true,
            alwaysLoad = false,
            markdownBody = """
                # Procedural Luau 3D Construction Patterns
                - Note Roblox `Cylinder` axis runs along **local X**, NOT Y! Rotate `CFrame.Angles(0, 0, math.rad(90))` for vertical pillars/barrels.
                - Build bevels/tapers cleanly with `WedgePart` (slope faces `-Z`/`+Y`) and `CornerWedgePart` for 45° corners.
                - Build curved arches/rings/gears via parametric segment loops:
                  `theta = (i / segs) * arcAngle`, chord length = `2 * radius * math.sin(stepAngle / 2) + 0.01` (tiny overlap closes hairline cracks!).
                - Wrap CSG `UnionAsync` / `SubtractAsync` in `pcall` (keep a fallback part assembly if CSG fails in headless/mobile Rustudio).
                - Use `AssetService:CreateEditableMesh()` when creating custom organic/beveled low-poly blades, crystals, shields, or terrain chunks, verifying outward winding order & normals!
                - Avoid `Instance.new(cls, parent)` 2nd argument — set all properties & `CFrame` first, then assign `Parent` last.
            """.trimIndent()
        ),
        SkillEntity(
            id = "roblox-3d-mesh-pbr-blender",
            name = "External Mesh & PBR Pipeline (Blender/GLB/OBJ)",
            description = "UV, quad/tri topology, baked normals/roughness/metalness SurfaceAppearance, pivot, scale, and Roblox import specs.",
            tagsCsv = "roblox,3d,blender,glb,pbr,mesh",
            sourcePack = "bundled_3d_hard",
            enabled = true,
            alwaysLoad = false,
            markdownBody = """
                # High-Precision External Mesh & PBR Checklist
                - Apply Scale/Rotation (`Ctrl+A`) before export; keep `+Y Up`, `-Z Forward` (GLB/FBX).
                - Triangulate non-planar quads, recalculate normals outward (`Shift+N`), merge duplicate vertices, zero internal hidden faces.
                - Roblox `SurfaceAppearance` PBR maps (1024×1024 or 512×512 mobile): ColorMap, NormalMap (OpenGL tangent-space), RoughnessMap, MetalnessMap.
                - Max 20,000 tris per single MeshPart (target much lower for mobile!). Split glass/emissive/animated parts into separate meshes.
                - Set `CollisionFidelity` intentionally: `Box` for trim/small props, `Hull` for solid convex bodies, `PreciseConvexDecomposition` only for walkable arches/interiors.
            """.trimIndent()
        ),
        SkillEntity(
            id = "roblox-3d-qa-inspection",
            name = "3D Model HARD QA Inspection Rubric",
            description = "Strict defect-hunting checklist comparing built 3D geometry against turnaround image, depth map, scale, welds, and z-fighting.",
            tagsCsv = "roblox,3d,qa,verification",
            sourcePack = "bundled_3d_hard",
            enabled = true,
            alwaysLoad = false,
            markdownBody = """
                # HARD 3D QA VERDICT RUBRIC
                Inspect every built 3D model against the task brief + reference images + Rustudio hierarchy/console.
                Return strictly: `VERDICT: PASS` or `VERDICT: FAIL`, followed by numbered defects with **exact part name + stud offset/fix**.

                Fail immediately if ANY defect exists:
                1. **Silhouette mismatch** vs Nano Banana 3 front/side/3/4 turnaround or depth/normal map.
                2. **Floating / clipped parts** (`gap > 0.01 studs`) or un-offset coplanar faces causing z-fighting.
                3. **Broken asymmetry** (left/right sub-parts misaligned).
                4. **Missing Secondary/Tertiary detail** (looks like primitive boxes/blocks only).
                5. **Wrong orientation/scale** (e.g., sideways Cylinder axis, tool grip misaligned, doorway < 7 studs).
                6. **Physics/Hierarchy bugs** (unanchored static prop, unwelded tool, missing `PrimaryPart`, console errors).
                7. **Budget exceeded** (excessive parts/tris for mobile Roblox).
                8. **Flat materials** (everything `Plastic` with no roughness/metal/accent contrast).
            """.trimIndent()
        )
    )
}
