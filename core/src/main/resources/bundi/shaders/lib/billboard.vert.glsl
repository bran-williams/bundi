// Vertex snippet: keeps a quad facing the camera while preserving the model's X and Y scale.
mat4 billboardModelView = viewMatrix * modelMatrix;
billboardModelView[0][0] = length(vec3(modelMatrix[0]));
billboardModelView[0][1] = 0.0;
billboardModelView[0][2] = 0.0;
billboardModelView[1][0] = 0.0;
billboardModelView[1][1] = length(vec3(modelMatrix[1]));
billboardModelView[1][2] = 0.0;
billboardModelView[2][0] = 0.0;
billboardModelView[2][1] = 0.0;
billboardModelView[2][2] = 1.0;
passViewPos = billboardModelView * localPosition;
gl_Position = projectionMatrix * passViewPos;
