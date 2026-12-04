# Bundi Engine

OpenGL rendering engine written in Java. 

## Modules
#### Voxel
![voxel](https://raw.githubusercontent.com/bran-williams/test-engine/master/screenshots/mineman.png)

#### Physically Based Rendering
![pbr_bamboo](https://raw.githubusercontent.com/bran-williams/test-engine/master/screenshots/pbr_bamboo.png)

![pbr_rustediron](https://raw.githubusercontent.com/bran-williams/test-engine/master/screenshots/pbr_rustediron.png)

## Usage
- Using this application requires cloning this repo and creating run configurations for the submodules.
- This project is built using gradle build scripts, so import the gradle project into your IDE. 

### Clone
- Clone this repository.

<pre>
git clone https://github.com/bran-williams/bundi.git
</pre>

### IntelliJ
- To run a submodule, create a new run configuration
    * New Run Configuration... -> Application

- Give it a name, set the main class to the main class defined within the submodule
    * `com.branwilliams.bundi.voxel.VoxelMain`

- The [EngineLauncher](core/src/main/java/com/branwilliams/bundi/engine/core/launcher/EngineLauncher.java) needs a launch configuration (in JSON), so set the program arguments to a valid launch configuration
    * [voxel.json](run/voxel.json)

- Set working directory to /run/

- Set module to the submodule.
    *  `voxel.main`
