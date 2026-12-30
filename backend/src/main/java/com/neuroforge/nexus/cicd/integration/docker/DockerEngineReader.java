package com.neuroforge.nexus.cicd.integration.docker;

import com.neuroforge.nexus.cicd.integration.docker.DockerObservationDtos.ContainerIdentity;
import com.neuroforge.nexus.cicd.integration.docker.DockerObservationDtos.ContainerInspection;
import com.neuroforge.nexus.cicd.integration.docker.DockerObservationDtos.ContainerQuery;
import com.neuroforge.nexus.cicd.integration.docker.DockerObservationDtos.ContainerSnapshot;
import com.neuroforge.nexus.cicd.integration.docker.DockerObservationDtos.ContainerStatistics;
import com.neuroforge.nexus.cicd.integration.docker.DockerObservationDtos.EngineDiskUsage;
import com.neuroforge.nexus.cicd.integration.docker.DockerObservationDtos.EngineInfoSnapshot;
import com.neuroforge.nexus.cicd.integration.docker.DockerObservationDtos.EngineVersionInfo;
import com.neuroforge.nexus.cicd.integration.docker.DockerObservationDtos.EventBatch;
import com.neuroforge.nexus.cicd.integration.docker.DockerObservationDtos.EventWindow;
import com.neuroforge.nexus.cicd.integration.docker.DockerObservationDtos.ImageIdentity;
import com.neuroforge.nexus.cicd.integration.docker.DockerObservationDtos.ImageInspection;
import com.neuroforge.nexus.cicd.integration.docker.DockerObservationDtos.ImageQuery;
import com.neuroforge.nexus.cicd.integration.docker.DockerObservationDtos.ImageSnapshot;
import java.util.List;

/**
 * Narrow, strictly read-only contract between Docker observation logic and the
 * underlying transport. Intentionally omits generic request/forwarding/exec/mutation methods.
 */
public interface DockerEngineReader {

    DockerEngineCapabilities capabilities();

    EngineVersionInfo version();

    EngineInfoSnapshot information();

    List<ContainerSnapshot> containers(ContainerQuery query);

    ContainerInspection inspectContainer(ContainerIdentity container);

    List<ImageSnapshot> images(ImageQuery query);

    ImageInspection inspectImage(ImageIdentity image);

    ContainerStatistics statistics(ContainerIdentity container);

    EngineDiskUsage diskUsage();

    EventBatch events(EventWindow window);
}
