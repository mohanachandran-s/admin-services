#!/bin/bash
# Installs the pms-partner alias chart. Partner management runs inside admin-service (namespace admin);
# pms-partner and pms-policy are ExternalName Services, plus the unchanged VirtualService (/v1/partnermanager,
# /v1/policymanager). pms-policy keeps mosip.pms.policymanager.url=http://pms-policy.pms working.
# Install deploy/admin first.
## Usage: ./install.sh [kubeconfig]

if [ $# -ge 1 ] ; then
  export KUBECONFIG=$1
fi

NS=pms
CHART_VERSION=0.0.2-develop
ADMIN_NS=admin
COPY_UTIL=../copy_cm_func.sh

echo Create $NS namespace
kubectl create ns $NS

function installing_pms() {
  echo Istio label
  kubectl label ns $NS istio-injection=enabled --overwrite
  helm repo update

  echo Copy configmaps
  $COPY_UTIL configmap global default $NS
  $COPY_UTIL configmap artifactory-share artifactory $NS
  $COPY_UTIL configmap config-server-share config-server $NS

  INTERNAL_API_HOST=$(kubectl get cm global -o jsonpath={.data.mosip-api-internal-host})
  PMP_UI_HOST=$(kubectl get cm global -o jsonpath={.data.mosip-pmp-host})

  PARTNER_MANAGER_SERVICE_NAME="pms-partner"

  echo Waiting for admin-service, which serves /v1/partnermanager and /v1/policymanager
  kubectl -n $ADMIN_NS rollout status deploy/admin-service

  # A pms-policy release from before the partner/policy merge owns a Service named pms-policy, which this chart
  # now creates (policyAlias.enabled). Stop instead of failing half-way in helm.
  if helm -n $NS status pms-policy > /dev/null 2>&1; then
    echo "Release pms-policy exists in $NS: uninstall it first (helm -n $NS delete pms-policy)"
    exit 1
  fi

  # pms-partner is alias-only: ExternalName Services pms-partner and pms-policy to
  # admin-service.$ADMIN_NS.svc.cluster.local, no pod.
  echo Installing partner manager alias
  helm -n $NS install $PARTNER_MANAGER_SERVICE_NAME mosip/pms-partner \
  --set istio.corsPolicy.allowOrigins[0].prefix=https://$PMP_UI_HOST \
  --set alias.externalName=admin-service.$ADMIN_NS.svc.cluster.local \
  --version $CHART_VERSION

  kubectl -n $NS get svc $PARTNER_MANAGER_SERVICE_NAME pms-policy

  echo Installed pms services

  echo "Partner management portal URL: https://$PMP_UI_HOST/pmp-ui-v2/"
  return 0
}

# set commands for error handling.
set -e
set -o errexit   ## set -e : exit the script if any statement returns a non-true return value
set -o nounset   ## set -u : exit the script if you try to use an uninitialised variable
set -o errtrace  # trace ERR through 'time command' and other functions
set -o pipefail  # trace ERR through pipes
installing_pms   # calling function
