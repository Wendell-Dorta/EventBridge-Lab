Rails.application.routes.draw do
  namespace :api do
    namespace :v1 do
      namespace :notifications do
        get "health", to: "health#show"
        get "deliveries", to: "deliveries#index"
        resources :webhooks, only: %i[index create destroy]
      end
    end
  end
end
