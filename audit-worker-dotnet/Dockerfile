FROM mcr.microsoft.com/dotnet/sdk:8.0 AS build
WORKDIR /src

COPY src/EventBridge.AuditWorker/EventBridge.AuditWorker.csproj src/EventBridge.AuditWorker/
RUN dotnet restore src/EventBridge.AuditWorker/EventBridge.AuditWorker.csproj

COPY src/EventBridge.AuditWorker/ src/EventBridge.AuditWorker/
RUN dotnet publish src/EventBridge.AuditWorker/EventBridge.AuditWorker.csproj -c Release -o /app/publish --no-restore

FROM mcr.microsoft.com/dotnet/aspnet:8.0 AS runtime
WORKDIR /app

COPY --from=build /app/publish .
ENV ASPNETCORE_URLS=http://+:8081
EXPOSE 8081
USER app

ENTRYPOINT ["dotnet", "EventBridge.AuditWorker.dll"]
